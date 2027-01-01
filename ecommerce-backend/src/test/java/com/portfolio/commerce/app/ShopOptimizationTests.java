package com.portfolio.commerce.app;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.portfolio.commerce.app.dto.CreateOrderRequest;
import com.portfolio.commerce.app.entity.*;
import com.portfolio.commerce.app.repository.*;
import com.portfolio.commerce.app.service.*;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:shopoptimization;MODE=MYSQL;DB_CLOSE_DELAY=-1",
    "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShopOptimizationTests {
    @Autowired ShopService shop;
    @Autowired ProductRepository products;
    @Autowired UserProfileRepository users;
    @Autowired OrderRepository orders;
    @Autowired EntityManagerFactory emf;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;

    private Product product(String category, String name, int stock) {
        return products.save(new Product(UUID.randomUUID().toString(), name, category, "description",
            new BigDecimal("10.00"), stock, ""));
    }

    private String user() {
        String id = "test-" + UUID.randomUUID();
        users.save(new UserProfile(id, "Tester", "normal", "low"));
        return id;
    }

    private CreateOrderRequest buy(Product product) {
        return new CreateOrderRequest("DIRECT_BUY", null, product.getId(), 1, null);
    }

    @Test
    void lastItemCanOnlyBePurchasedOnceAcrossConcurrentTransactions() throws Exception {
        Product product = product("concurrency", "last item", 1);
        String user = user();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch ready = new CountDownLatch(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> attempts = new ArrayList<>();
            for (int i = 0; i < 8; i++) attempts.add(pool.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                try { shop.createOrder(user, buy(product)); return true; }
                catch (BusinessException expected) { return false; }
            }));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int successes = 0;
            for (Future<Boolean> attempt : attempts) if (attempt.get(20, TimeUnit.SECONDS)) successes++;
            assertEquals(1, successes);
            assertEquals(0, products.findById(product.getId()).orElseThrow().getStock());
            assertEquals(1, orders.findByUserIdOrderByCreatedAtDesc(user).size());
        } finally { start.countDown(); pool.shutdownNow(); }
    }

    @Test
    void conditionalStockUpdatesRollBackAsOneTransaction() {
        Product first = product("rollback", "available", 3);
        Product second = product("rollback", "sold out", 0);
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(transactions).execute(status -> {
            assertEquals(1, products.reserveStock(first.getId(), 2));
            if (products.reserveStock(second.getId(), 1) == 0) throw new IllegalStateException("sold out");
            return null;
        }));
        assertEquals(3, products.findById(first.getId()).orElseThrow().getStock());
    }

    @Test
    void productsAreFilteredAndPagedInStableOrderWithLiteralWildcards() {
        String category = UUID.randomUUID().toString();
        Product first = product(category, "100% match", 10);
        Product second = product(category, "second", 10);
        product(category, "third", 10);
        var page0 = shop.listProducts(null, category, 0, 2);
        var page1 = shop.listProducts(null, category, 1, 2);
        assertEquals(3, page0.getTotalElements());
        assertEquals(List.of(first.getId(), second.getId()), page0.map(p -> p.productId()).getContent());
        assertEquals(1, page1.getNumberOfElements());
        assertEquals(1, shop.listProducts("%", category, 0, 20).getTotalElements());
        assertThrows(BusinessException.class, () -> shop.listProducts(null, null, -1, 20));
        assertThrows(BusinessException.class, () -> shop.listProducts(null, null, 0, 101));
    }

    @Test
    void orderPagesAreOwnerScopedAndUseConstantNumberOfQueries() {
        String owner = user();
        String other = user();
        Product product = product("orders", "with image", 20);
        for (int i = 0; i < 3; i++) shop.createOrder(owner, buy(product));
        shop.createOrder(other, buy(product));
        var statistics = emf.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        var page = shop.listOrders(owner, "PENDING_PAYMENT", 0, 2);
        assertEquals(3, page.getTotalElements());
        assertEquals(2, page.getNumberOfElements());
        assertTrue(page.stream().allMatch(order -> order.items().size() == 1));
        assertEquals(4, statistics.getPrepareStatementCount(), "page + count + batch items + batch products");
        var next = shop.listOrders(owner, "PENDING_PAYMENT", 1, 2);
        assertEquals(1, next.getNumberOfElements());
        assertFalse(page.stream().anyMatch(order -> order.orderNo().equals(next.getContent().get(0).orderNo())));
    }

    @Test
    void httpPaginationValidatesBoundsAndPreservesLegacyArrayContract() throws Exception {
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"zhangsan\",\"password\":\"test-only-user-54\"}"))
            .andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/shop/products").param("size", "1").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(get("/api/shop/products/page").param("size", "1").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.page").value(0));
        mvc.perform(get("/api/shop/orders/page").param("page", "-1").session(session))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/shop/products/page")).andExpect(status().isUnauthorized());
    }
}
