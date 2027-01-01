"""HTTP boundary tests: real routes, fake business/model calls, no external API traffic."""
import os
import unittest
from concurrent.futures import ThreadPoolExecutor
from unittest.mock import patch, Mock

from fastapi import HTTPException
from fastapi.responses import JSONResponse
from fastapi.testclient import TestClient
from redis import RedisError

with patch.dict(os.environ, {
    "AGENT_SESSION_MEMORY_BACKEND": "memory",
    "AGENT_WORKFLOW_STORAGE_BACKEND": "memory",
    "AGENT_VECTOR_BACKEND": "memory",
    "AGENT_OPENAI_API_KEY": "",
}):
    from api import routes
from api.access import session_owners, SessionOwners


class ApiAccessTests(unittest.TestCase):
    def setUp(self):
        self.env = patch.dict(os.environ, {
            "AGENT_SERVICE_AUTH_TOKEN": "test-service",
            "AGENT_ADMIN_AUTH_TOKEN": "test-admin",
            "AGENT_SESSION_MEMORY_BACKEND": "memory",
        })
        self.env.start()
        self.addCleanup(self.env.stop)
        session_owners.cache_clear()
        self.addCleanup(session_owners.cache_clear)
        self.client = TestClient(routes.app)
        self.addCleanup(self.client.close)
        self.chat_mock = patch.object(routes.agent, "chat", return_value=JSONResponse({"ok": True})).start()
        self.resume_mock = patch.object(routes.agent, "resume", return_value=JSONResponse({"ok": True})).start()
        self.addCleanup(patch.stopall)
        self.service = {"Authorization": "Bearer test-service", "X-Agent-User-Id": "U1"}
        self.admin = {"Authorization": "Bearer test-admin"}
        self.chat = {"session_id": "session-1", "runtime_user_id": "U1", "user_message": "hello"}

    def claim(self):
        self.assertEqual(200, self.client.post("/chat", headers=self.service, json=self.chat).status_code)

    def test_public_health_and_credentials_required_for_every_protected_route(self):
        self.assertEqual(200, self.client.get("/health").status_code)
        self.assertEqual(200, self.client.get("/capabilities").status_code)
        for path in ["/chat", "/chat/resume", "/eval/run", "/knowledge/reload", "/feedback/submit"]:
            with self.subTest(path=path):
                self.assertEqual(401, self.client.post(path, json={}).status_code)
        self.assertEqual(401, self.client.get("/sessions/session-1/trace").status_code)
        self.assertEqual(401, self.client.post("/chat", headers={"Authorization": "Bearer wrong"}, json=self.chat).status_code)
        self.assertEqual(403, self.client.post("/chat", headers={"Authorization": "Bearer test-service"}, json=self.chat).status_code)
        self.chat_mock.assert_not_called()

    def test_spoofed_user_and_session_takeover_are_rejected(self):
        self.claim()
        other = {**self.service, "X-Agent-User-Id": "U2"}
        self.assertEqual(403, self.client.post("/chat", headers=other, json=self.chat).status_code)
        self.assertEqual(403, self.client.post("/chat", headers=other, json={**self.chat, "runtime_user_id": "U2"}).status_code)
        self.assertEqual(403, self.client.get("/sessions/session-1/trace", headers=other).status_code)
        self.assertEqual(200, self.client.get("/sessions/session-1/trace", headers=self.service).status_code)
        self.assertEqual(200, self.client.get("/sessions/session-1/trace", headers=self.admin).status_code)
        self.assertEqual(403, self.client.get("/sessions/unknown/trace", headers=self.service).status_code)
        self.assertEqual(1, self.chat_mock.call_count)

    def test_management_endpoints_require_distinct_admin_credential(self):
        for path in ["/eval/run", "/knowledge/reload", "/feedback/submit"]:
            self.assertEqual(403, self.client.post(path, headers=self.service, json={}).status_code)
        with patch.object(routes.eval_runner, "run", return_value=JSONResponse({"ok": True})) as run:
            self.assertEqual(200, self.client.post("/eval/run", headers=self.admin, json={}).status_code)
            run.assert_called_once()
        with patch.object(routes, "reset_hybrid_index_and_cache"), patch.object(routes, "get_knowledge_index") as index:
            index.return_value = (Mock(version="test", documents=[], vector_store=None, sync_mode="memory"), None)
            self.assertEqual(200, self.client.post("/knowledge/reload", headers=self.admin).status_code)

    def test_resume_uses_authenticated_identity_instead_of_claimed_reviewer_role(self):
        self.claim()
        body = {"session_id": "session-1", "workflow_id": "w1", "resume_token": "r1",
                "reviewer_id": "forged-admin", "reviewer_role": "after_sale_manager", "decision": "approved"}
        self.assertEqual(200, self.client.post("/chat/resume", headers=self.service, json=body).status_code)
        actual = self.resume_mock.call_args.args[0]
        self.assertEqual("U1", actual.runtime_user_id)
        self.assertEqual("U1", actual.reviewer_id)
        self.assertEqual("customer_confirmation", actual.reviewer_role)
        self.assertEqual(403, self.client.post("/chat/resume", headers={**self.service, "X-Agent-User-Id": "U2"}, json=body).status_code)
        self.assertEqual(200, self.client.post("/chat/resume", headers=self.admin, json=body).status_code)
        self.assertEqual("after_sale_manager", self.resume_mock.call_args.args[0].reviewer_role)

    def test_missing_or_equal_server_tokens_fail_closed(self):
        for values in [{"AGENT_SERVICE_AUTH_TOKEN": ""}, {"AGENT_ADMIN_AUTH_TOKEN": "test-service"}]:
            with patch.dict(os.environ, values):
                self.assertEqual(503, self.client.post("/chat", headers=self.service, json=self.chat).status_code)
        with patch.dict(os.environ, {"AGENT_ADMIN_AUTH_TOKEN": ""}):
            self.assertEqual(401, self.client.post("/eval/run", headers=self.admin, json={}).status_code)

    def test_authorization_storage_failure_blocks_business_execution(self):
        store = session_owners()
        store.redis = Mock()
        store.redis.set.side_effect = RedisError("unavailable")
        self.assertEqual(503, self.client.post("/chat", headers=self.service, json=self.chat).status_code)
        self.chat_mock.assert_not_called()

    def test_concurrent_claims_cannot_reassign_an_existing_session(self):
        store = SessionOwners()
        def claim(owner):
            try:
                store.check("shared", owner, create=True)
                return owner
            except HTTPException:
                return None
        with ThreadPoolExecutor(max_workers=8) as executor:
            results = list(executor.map(claim, [f"U{i}" for i in range(8)]))
        self.assertEqual(1, sum(value is not None for value in results))


if __name__ == "__main__":
    unittest.main()
