"""示例商城业务后端集成层。应用代码从业务服务获取实时订单事实。"""

from __future__ import annotations

import json
import os
import re
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Literal
from uuid import uuid4

import httpx
import yaml
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from config.settings import ecommerce_base_url, load_service_env

DEMO_SEED_ORDER_MIRRORS: dict[str, dict[str, Any]] = {
    "SO20260601090000008-a1000008": {
        "orderNo": "SO20260601090000008-a1000008",
        "totalAmount": 599.0,
        "userId": "U1001",
        "paymentStatus": "PAID",
        "fulfillmentStatus": "PAID_PENDING_SHIPMENT",
        "items": [{"productName": "降噪蓝牙耳机"}],
    },
    "SO20260602103000009-a1000009": {
        "orderNo": "SO20260602103000009-a1000009",
        "userId": "U1001",
        "paymentStatus": "PAID",
        "fulfillmentStatus": "SHIPPED",
        "logisticsStatus": "IN_TRANSIT",
        "items": [{"productName": "65W GaN 快充充电器"}],
    },
    "SO20260712090000010-a1000010": {
        "orderNo": "SO20260712090000010-a1000010",
        "userId": "U1001",
        "paymentStatus": "PAID",
        "fulfillmentStatus": "DELIVERED",
        "logisticsStatus": "SIGNED",
        "deliveredAt": "2026-07-12T09:00:00",
        "returnable": True,
        "items": [{"productName": "降噪蓝牙耳机", "returnable": True}],
    },
}

DEMO_SEED_PRODUCT_MIRRORS: list[dict[str, Any]] = [
    {
        "id": 1,
        "name": "降噪蓝牙耳机",
        "code": "SKU-AUD-101",
        "category": "消费电子",
        "price": 599.0,
        "stock": 520,
        "active": True,
        "returnable": True,
        "highlights": "通勤首选；支持快充；参加会员满减活动",
        "promotion": {
            "promotionName": "消费电子活动会场",
            "promotionType": "member_discount",
            "discountSummary": "耳机、音箱和快充配件进入 618 消费电子会场，活动价和会员条件以结算页为准。",
            "promotionPrice": 529.0,
            "requiredMemberLevel": "gold",
            "conditionSummary": "金卡会员专享",
        },
    }
]

DEMO_SEED_AFTER_SALE_MIRRORS: dict[str, list[dict[str, Any]]] = {
    "SO20260602103000009-a1000009": [
        {
            "requestId": "AS-STORY-REFUND-0009",
            "orderNo": "SO20260602103000009-a1000009",
            "userId": "U1001",
            "requestType": "REFUND",
            "status": "REVIEWING",
        }
    ]
}


def local_fixture_enabled() -> bool:
    """业务种子镜像只供本地验证模式使用，不能掩盖在线接口故障。"""
    return os.getenv("AGENT_OFFLINE_FACTS") == "1"


def _with_fact_source(value: dict[str, Any], source: str) -> dict[str, Any]:
    return {**value, "_fact_source": source}

def delegated_service_headers(current_user_id: str | None) -> dict[str, str]:
    """总演习只用业务事实中的当前用户构造已认证 Agent 服务身份。"""
    load_service_env()
    user_id = str(current_user_id or "").strip()
    token = os.getenv("AGENT_ECOMMERCE_SERVICE_TOKEN", os.getenv("AGENT_SERVICE_AUTH_TOKEN", "")).strip()
    if not user_id or not token:
        return {}
    return {"X-Agent-Service-Token": token, "X-Agent-User-Id": user_id}

def ecommerce_get(
    path: str,
    *,
    delegated_user_id: str | None = None,
) -> dict[str, Any] | list[Any] | None:
    """封装业务后端 GET 调用，统一处理响应结构和错误边界。"""
    # 应用业务后端通常运行在 localhost；不继承宿主机 HTTP 代理，避免本地请求被代理劫持。
    with httpx.Client(timeout=5, trust_env=False) as client:
        response = client.get(
            f"{ecommerce_base_url()}{path}",
            headers=delegated_service_headers(delegated_user_id),
        )
    response.raise_for_status()
    payload = response.json()
    if not isinstance(payload, dict) or payload.get("success") is not True:
        return None
    return payload.get("data")

def order_fact_from_ecommerce(target_order_no: str, current_user_id: str) -> dict[str, Any] | None:
    """从业务后端读取订单事实；失败时返回空值，交给 Agent 降级或转人工。"""
    try:
        order = ecommerce_get(f"/api/orders/{target_order_no}", delegated_user_id=current_user_id)
    except Exception:
        order = None
    if isinstance(order, dict):
        enriched = _with_fact_source(order, "business_api")
        items = enriched.get("items") or []
        product_facts: list[dict[str, Any]] = []
        for item in items:
            if not isinstance(item, dict) or item.get("productId") is None:
                product_facts.append(item)
                continue
            try:
                product = ecommerce_get(f"/api/products/{item['productId']}")
            except Exception:
                product = None
            product_facts.append({**item, "returnable": product.get("returnable")} if isinstance(product, dict) else item)
        if product_facts:
            enriched["items"] = product_facts
            returnability = [item.get("returnable") for item in product_facts if isinstance(item, dict)]
            if returnability and all(value is True for value in returnability):
                enriched["returnable"] = True
            elif any(value is False for value in returnability):
                enriched["returnable"] = False
            else:
                enriched["returnable"] = None
        return enriched
    if not local_fixture_enabled():
        return None
    mirror = DEMO_SEED_ORDER_MIRRORS.get(target_order_no)
    return _with_fact_source(mirror, "local_demo_fixture") if mirror else None


def context_product_id(user_message: str, runtime_context: dict[str, Any] | None) -> int | None:
    """只用当前页面 ID 解析指代，不将页面传来的价格或描述当作业务事实。"""
    context = runtime_context or {}
    question = context.get("userQuestion", user_message)
    if not isinstance(question, str):
        return None
    # 明确询问另一个品类时，保留用户本轮指定的目标。
    if any(term in question for term in PRODUCT_QUERY_TERMS):
        return None
    if not (re.search(r"(?:这|那)(?:个|件|款)(?:商品|产品)?|当前商品|本商品", question)
            or question.strip(" ？?。！!") in {"咨询", "介绍一下", "介绍", "多少钱", "有货吗"}):
        return None
    product_id = context.get("relatedProductId")
    if isinstance(product_id, bool) or not re.fullmatch(r"[1-9]\d*", str(product_id)):
        return None
    return int(product_id)


def products_from_ecommerce(keyword: str, product_id: int | None = None) -> list[dict[str, Any]] | None:
    """查询实时商品事实；应用离线演练只回退到固定、可识别的商品样例。"""
    try:
        if product_id is not None:
            product = ecommerce_get(f"/api/products/{product_id}")
            if not isinstance(product, dict):
                return None
            if product.get("id") != product_id or product.get("active") is not True:
                return []
            return [_with_fact_source(product, "business_api")]
        query_keyword = product_query_keyword(keyword)
        products = ecommerce_get(f"/api/products?{httpx.QueryParams({'keyword': query_keyword})}")
    except httpx.HTTPStatusError as exc:
        if product_id is not None and exc.response.status_code == 404:
            return []
        products = None
    except Exception:
        products = None
    if product_id is not None:
        return None
    if isinstance(products, list):
        # 描述可能提到兼容的商品（例如充电器支持手机），优先返回名称匹配的主体商品。
        matches = [item for item in products if isinstance(item, dict) and item.get("active") is True]
        matches.sort(key=lambda item: query_keyword.casefold() not in str(item.get("name") or "").casefold())
        return [_with_fact_source(item, "business_api") for item in matches]
    if not local_fixture_enabled():
        return None
    normalized = keyword.replace(" ", "")
    return [
        _with_fact_source(item, "local_demo_fixture")
        for item in DEMO_SEED_PRODUCT_MIRRORS
        if any(term in normalized for term in ("耳机", "降噪", "通勤")) and "耳机" in str(item.get("name"))
    ]


PRODUCT_QUERY_TERMS = (
    "降噪蓝牙耳机", "降噪耳机", "耳机", "音箱", "充电器", "投影仪", "键盘",
    "手机", "平板", "笔记本", "显示器", "相机", "扫地机", "空调", "空气净化器",
    "智能门锁", "吹风机", "咖啡机", "智能手表", "户外电源",
)


def product_query_keyword(user_message: str) -> str:
    """把自然语言商品咨询收窄成业务后端可搜索的关键词。"""
    for term in PRODUCT_QUERY_TERMS:
        if term in user_message:
            return "降噪" if term in {"降噪蓝牙耳机", "降噪耳机"} else term
    return user_message.strip()


def after_sale_requests_from_ecommerce(order_id: str, current_user_id: str) -> list[dict[str, Any]] | None:
    """按订单号读取售后进度；None 表示业务接口不可用，空列表表示确认没有记录。"""
    try:
        order = order_fact_from_ecommerce(order_id, current_user_id)
        if not current_user_id:
            raise ValueError("missing_current_user_id")
        requests = ecommerce_get(
            f"/api/after-sale/requests?orderNo={order_id}",
            delegated_user_id=current_user_id,
        )
    except Exception:
        requests = None
    if isinstance(requests, list):
        return [_with_fact_source(item, "business_api") for item in requests if isinstance(item, dict)]
    if not local_fixture_enabled():
        return None
    return [_with_fact_source(item, "local_demo_fixture") for item in DEMO_SEED_AFTER_SALE_MIRRORS.get(order_id, [])]
