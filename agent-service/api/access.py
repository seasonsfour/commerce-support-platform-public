"""Service/admin authentication and durable, immutable session ownership."""
from __future__ import annotations

import os
import secrets
from dataclasses import dataclass
from functools import lru_cache
from threading import Lock

from fastapi import Depends, Header, HTTPException
from redis import Redis, RedisError
from redis.backoff import NoBackoff
from redis.retry import Retry


@dataclass(frozen=True)
class Identity:
    role: str
    user_id: str | None = None


def authenticate(authorization: str | None = Header(default=None),
                 x_agent_user_id: str | None = Header(default=None)) -> Identity:
    service = os.getenv("AGENT_SERVICE_AUTH_TOKEN", "").strip()
    admin = os.getenv("AGENT_ADMIN_AUTH_TOKEN", "").strip()
    if not service or (admin and secrets.compare_digest(service.encode(), admin.encode())):
        raise HTTPException(503, "Agent authentication is not configured correctly")
    scheme, _, token = (authorization or "").partition(" ")
    if scheme.lower() != "bearer" or not token:
        raise HTTPException(401, "Bearer credentials required", headers={"WWW-Authenticate": "Bearer"})
    if admin and secrets.compare_digest(token.encode(), admin.encode()):
        return Identity("admin")
    if secrets.compare_digest(token.encode(), service.encode()):
        if not x_agent_user_id or not x_agent_user_id.strip():
            raise HTTPException(403, "Trusted user identity required")
        return Identity("service", x_agent_user_id.strip())
    raise HTTPException(401, "Invalid credentials", headers={"WWW-Authenticate": "Bearer"})


def require_admin(identity: Identity = Depends(authenticate)) -> Identity:
    if identity.role != "admin":
        raise HTTPException(403, "Administrator access required")
    return identity


class SessionOwners:
    def __init__(self) -> None:
        self.local: dict[str, str] = {}
        self.lock = Lock()
        self.namespace = os.getenv("AGENT_SESSION_MEMORY_NAMESPACE", "commerce-support")
        # Memory mode is only for explicitly configured offline/single-process tests.
        self.redis = None if os.getenv("AGENT_SESSION_MEMORY_BACKEND") == "memory" else Redis.from_url(
            os.getenv("AGENT_SESSION_REDIS_URL", "redis://127.0.0.1:6379/0"),
            decode_responses=True, socket_connect_timeout=1, socket_timeout=1,
            retry=Retry(NoBackoff(), 0))

    def check(self, session_id: str, owner: str | None, *, create: bool = False) -> str:
        if not session_id.strip() or len(session_id) > 200 or (create and not owner):
            raise HTTPException(400, "Valid session and owner required")
        try:
            if self.redis is not None:
                key = f"{self.namespace}:api-owner:{session_id}"
                if create:
                    self.redis.set(key, owner, nx=True)
                stored = self.redis.get(key)
            else:
                with self.lock:
                    if create:
                        self.local.setdefault(session_id, owner)
                    stored = self.local.get(session_id)
        except RedisError:
            raise HTTPException(503, "Session authorization store unavailable") from None
        # Ownership does not expire independently of traces/checkpoints: an old ID cannot be reassigned.
        if stored is None or (owner is not None and stored != owner):
            raise HTTPException(403, "Session access denied")
        return stored


@lru_cache(maxsize=1)
def session_owners() -> SessionOwners:
    return SessionOwners()


def authorize_session(identity: Identity, session_id: str, owner: str | None = None,
                      *, create: bool = False) -> str:
    if identity.role == "service":
        if owner is not None and owner != identity.user_id:
            raise HTTPException(403, "User identity mismatch")
        owner = identity.user_id
    return session_owners().check(session_id, owner, create=create)
