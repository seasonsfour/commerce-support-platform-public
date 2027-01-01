package com.portfolio.commerce.app;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import com.portfolio.commerce.app.session.CustomerServiceSessionStore;
import com.portfolio.commerce.app.repository.CustomerServiceSessionRepository;

class CustomerServiceRestartTests {
    @TempDir Path directory;
    record Runtime(LocalContainerEntityManagerFactoryBean factory, CustomerServiceSessionStore store) implements AutoCloseable {
        public void close() { factory.destroy(); }
    }
    Runtime open() {
        var datasource=new JdbcDataSource();
        datasource.setURL("jdbc:h2:file:"+directory.resolve("sessions").toAbsolutePath()+";MODE=MYSQL");
        datasource.setUser("sa");
        var factory=new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(datasource);factory.setPackagesToScan("com.portfolio.commerce.app.session");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","update"));factory.afterPropertiesSet();
        var emf=factory.getObject();
        var repository=new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(emf))
            .getRepository(CustomerServiceSessionRepository.class);
        return new Runtime(factory,new CustomerServiceSessionStore(repository,new JpaTransactionManager(emf)));
    }
    @Test void fullDatabaseReconnectRestoresConfirmationAndHandledState() {
        try(var first=open()) {
            first.store.getOrCreate("restart","U1");
            first.store.withLocked("restart","U1", () -> {
                var session=first.store.find("restart").orElseThrow();
                session.setWorkflowId("wf1");session.setResumeToken("token1");
                session.setHistoryJson("[]");first.store.save(session);return null;
            });
        }
        try(var second=open()) {
            var session=second.store.find("restart").orElseThrow();
            assertEquals("U1",session.getUserId());assertEquals("wf1",session.getWorkflowId());
            assertEquals("token1",session.getResumeToken());
            second.store.withLocked("restart","U1", () -> {
                var current=second.store.find("restart").orElseThrow();current.setHandled(true);
                second.store.save(current);return null;
            });
        }
        try(var third=open()) { assertTrue(third.store.find("restart").orElseThrow().isHandled()); }
    }
}
