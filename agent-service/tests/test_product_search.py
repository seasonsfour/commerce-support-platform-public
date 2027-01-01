import unittest
from unittest.mock import patch

import httpx

from integrations.ecommerce_client import product_query_keyword, products_from_ecommerce, context_product_id
from tools.planning import classify_intent
from tools.tool_runtime import search_products


class ProductSearchTests(unittest.TestCase):
    def test_page_reference_requires_valid_current_id(self):
        for question in ["介绍一下这个商品", "这个多少钱", "这款有货吗", "咨询"]:
            with self.subTest(question=question):
                self.assertEqual(context_product_id(question, {"relatedProductId": 13}), 13)
        self.assertIsNone(context_product_id("推荐手机", {"relatedProductId": 13}))
        self.assertIsNone(context_product_id("介绍一下这个商品", {}))
        for invalid in [True, -1, "../orders/1", 0, 1.5]:
            self.assertIsNone(context_product_id("介绍一下这个商品", {"relatedProductId": invalid}))

    @patch("integrations.ecommerce_client.ecommerce_get")
    def test_page_reference_fetches_live_detail_and_switches_page(self, get):
        get.side_effect = lambda path: {"id": int(path.rsplit("/", 1)[1]), "name": "咖啡机", "price": 1599,
                                        "stock": 88, "active": True, "description": "支持意式与美式"}
        for product_id in [13, 14]:
            products, trace = search_products("介绍一下这个商品\n[商城页面上下文]", {
                "relatedProductId": product_id, "userQuestion": "介绍一下这个商品", "price": 1,
            })
            get.assert_called_with(f"/api/products/{product_id}")
            self.assertEqual(trace.arguments["product_id"], product_id)
            self.assertIn("1599", trace.output_summary)
            self.assertIn("支持意式与美式", trace.output_summary)

    @patch("integrations.ecommerce_client.ecommerce_get")
    def test_page_reference_never_falls_back_to_another_product(self, get):
        for product in [{"id": 13, "active": False}, {"id": 14, "active": True}]:
            get.return_value = product
            self.assertEqual(products_from_ecommerce("这个商品", product_id=13), [])
        get.side_effect = httpx.HTTPStatusError("not found", request=httpx.Request("GET", "http://local/api/products/13"), response=httpx.Response(404))
        self.assertEqual(products_from_ecommerce("这个商品", product_id=13), [])

    def test_natural_language_keywords(self):
        for message, expected in [
            ("推荐手机", "手机"), ("帮我推荐一款手机", "手机"),
            ("手机有哪些优惠活动", "手机"), ("推荐平板", "平板"),
            ("推荐笔记本", "笔记本"), ("降噪蓝牙耳机多少钱", "降噪"),
            ("推荐手机充电器", "充电器"), ("XYZ123", "XYZ123"),
        ]:
            with self.subTest(message=message):
                self.assertEqual(product_query_keyword(message), expected)

    def test_product_routes_and_existing_routes(self):
        for message, expected in [
            ("推荐手机", "product_query"), ("手机", "product_query"),
            ("手机有哪些优惠活动", "product_query"), ("查询订单物流", "order_query"),
            ("手机怎么保修", "faq_query"),
        ]:
            with self.subTest(message=message):
                self.assertEqual(classify_intent(message), expected)

    @patch("integrations.ecommerce_client.ecommerce_get")
    def test_request_keyword_ranking_and_unpublished_filter(self, get):
        get.return_value = [
            {"name": "充电器", "description": "支持手机", "active": True},
            {"name": "旧手机", "active": False},
            {"name": "星河 X1 5G 手机", "active": True},
        ]
        products = products_from_ecommerce("推荐手机")
        query = httpx.URL("http://local" + get.call_args.args[0]).params
        self.assertEqual(query["keyword"], "手机")
        self.assertEqual([p["name"] for p in products], ["星河 X1 5G 手机", "充电器"])

    @patch("integrations.ecommerce_client.local_fixture_enabled", return_value=False)
    @patch("integrations.ecommerce_client.ecommerce_get", side_effect=httpx.ConnectError("offline"))
    def test_unavailable_differs_from_empty(self, get, fixture):
        self.assertIsNone(products_from_ecommerce("推荐手机"))

    @patch("tools.tool_runtime.products_from_ecommerce")
    def test_tool_results(self, query):
        query.return_value = None
        self.assertEqual(search_products("推荐手机")[1].error_type, "product_service_unavailable")
        query.return_value = []
        self.assertEqual(search_products("推荐手机")[1].error_type, "product_not_found")
        query.return_value = [{"name": "星河 X1 5G 手机", "price": 2999, "stock": 180}]
        products, trace = search_products("推荐手机")
        self.assertEqual(trace.status, "success")
        self.assertIn("星河 X1 5G 手机", trace.output_summary)
        self.assertIn("2999", trace.output_summary)


if __name__ == "__main__":
    unittest.main()
