import logging
from typing import Dict, Optional
from firebase_admin import messaging
from app.firebase_init import init_firebase

logger = logging.getLogger(__name__)


def send_push_notification(
    fcm_token: Optional[str],
    title: str,
    body: str,
    data_payload: Optional[Dict[str, str]] = None,
) -> bool:
    if not fcm_token:
        return False
    try:
        init_firebase()
        message = messaging.Message(
            notification=messaging.Notification(title=title, body=body),
            data=data_payload or {},
            token=fcm_token,
            android=messaging.AndroidConfig(priority="high"),
        )
        messaging.send(message)
        return True
    except Exception as exc:
        logger.warning("FCM push notification failed: %s", str(exc))
        return False
