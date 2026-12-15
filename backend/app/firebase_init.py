"""
Single place that initialises firebase_admin.

On Hugging Face there is no Application Default Credentials, so the service
account JSON text is read from FIREBASE_SERVICE_ACCOUNT_JSON. Firestore, Auth
token verification and FCM all work on the free Spark plan.
"""
import json
import logging
import threading

import firebase_admin
from firebase_admin import credentials

from app.config import get_settings

logger = logging.getLogger(__name__)
_lock = threading.Lock()


def init_firebase() -> firebase_admin.App:
    if firebase_admin._apps:
        return firebase_admin.get_app()
    with _lock:
        if firebase_admin._apps:
            return firebase_admin.get_app()
        settings = get_settings()
        options = {"projectId": settings.firebase_project_id} if settings.firebase_project_id else None
        raw = settings.firebase_service_account_json.strip()
        if raw:
            try:
                info = json.loads(raw)
            except json.JSONDecodeError as exc:
                # Never log the content: it is a private key.
                raise RuntimeError("FIREBASE_SERVICE_ACCOUNT_JSON is not valid JSON") from exc
            cred = credentials.Certificate(info)
            return firebase_admin.initialize_app(cred, options)
        logger.warning("FIREBASE_SERVICE_ACCOUNT_JSON not set; initialising Firebase without credentials.")
        return firebase_admin.initialize_app(options=options)
