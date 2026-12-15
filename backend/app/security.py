import logging
import re
import time
from typing import Dict, Optional, Tuple
from cryptography.fernet import Fernet
from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
import firebase_admin
from firebase_admin import auth as firebase_auth
from app.config import get_settings

security_scheme = HTTPBearer(auto_error=True)


class SensitiveDataRedactionFilter(logging.Filter):
    """Redacts OTPs, Bearer tokens, and secrets from all application logs."""

    OTP_PATTERN = re.compile(r"(otp[_\-\s:=]*['\"]?)(\d{4,8})(['\"]?)", re.IGNORECASE)
    BEARER_PATTERN = re.compile(r"(Bearer\s+)[A-Za-z0-9\-._~+/]+=*", re.IGNORECASE)

    def filter(self, record: logging.LogRecord) -> bool:
        msg = record.getMessage()
        msg = self.OTP_PATTERN.sub(r"\1[REDACTED_OTP]\3", msg)
        msg = self.BEARER_PATTERN.sub(r"\1[REDACTED_TOKEN]", msg)
        record.msg = msg
        record.args = ()
        return True


def configure_secure_logging() -> None:
    root_logger = logging.getLogger()
    root_logger.setLevel(logging.INFO)
    redactor = SensitiveDataRedactionFilter()
    for handler in root_logger.handlers:
        handler.addFilter(redactor)
    if not root_logger.handlers:
        stream_handler = logging.StreamHandler()
        stream_handler.addFilter(redactor)
        root_logger.addHandler(stream_handler)


class EphemeralOtpVault:
    """
    Stores OTPs ONLY in volatile process RAM encrypted with Fernet symmetric encryption.
    Never written to Firestore, GCS, or logs. Automatically purges expired or consumed OTPs.
    """

    def __init__(self) -> None:
        settings = get_settings()
        key = settings.otp_encryption_key.encode() if settings.otp_encryption_key else Fernet.generate_key()
        self._cipher = Fernet(key)
        self._store: Dict[str, Tuple[str, bytes, float]] = {}

    def _purge_expired(self) -> None:
        now = time.time()
        expired = [tid for tid, (_, _, exp) in self._store.items() if exp <= now]
        for tid in expired:
            del self._store[tid]

    def store_otp(self, task_id: str, user_id: str, otp_plaintext: str, ttl_seconds: int = 180) -> None:
        self._purge_expired()
        token = self._cipher.encrypt(otp_plaintext.encode("utf-8"))
        self._store[task_id] = (user_id, token, time.time() + ttl_seconds)

    def consume_otp(self, task_id: str, user_id: str) -> Optional[str]:
        self._purge_expired()
        entry = self._store.get(task_id)
        if not entry:
            return None
        owner_id, encrypted_token, expires_at = entry
        if owner_id != user_id:
            # Wrong user: do NOT consume/destroy the real owner's OTP.
            return None
        del self._store[task_id]
        if time.time() > expires_at:
            return None
        return self._cipher.decrypt(encrypted_token).decode("utf-8")


otp_vault = EphemeralOtpVault()


def init_firebase() -> None:
    if not firebase_admin._apps:
        firebase_admin.initialize_app()


async def get_current_user_id(
    credentials: HTTPAuthorizationCredentials = Depends(security_scheme),
) -> str:
    init_firebase()
    token = credentials.credentials
    try:
        decoded_token = firebase_auth.verify_id_token(token, check_revoked=True)
        uid = decoded_token.get("uid")
        if not uid:
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid user token")
        return uid
    except Exception as exc:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Authentication failed or token expired",
        ) from exc
