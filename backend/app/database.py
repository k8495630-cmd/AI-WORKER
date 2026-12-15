from datetime import datetime, timezone
from typing import Any, Dict, List, Optional
from google.cloud import firestore
from app.models import TaskRecord, TaskState


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


class FirestoreRepository:
    def __init__(self) -> None:
        self._db = None

    @property
    def db(self):
        # Lazy init so the app (and tests) can import without GCP credentials.
        if self._db is None:
            self._db = firestore.Client()
        return self._db

    def _user_ref(self, user_id: str):
        return self.db.collection("users").document(user_id)

    def save_chat_message(
        self, user_id: str, session_id: str, role: str, content: str, language: str, task_id: Optional[str] = None
    ) -> None:
        msg_ref = (
            self._user_ref(user_id)
            .collection("sessions")
            .document(session_id)
            .collection("messages")
            .document()
        )
        msg_ref.set(
            {
                "role": role,
                "content": content,
                "language": language,
                "task_id": task_id,
                "timestamp": utc_now_iso(),
            }
        )

    def get_recent_chat_history(self, user_id: str, session_id: str, limit: int = 20) -> List[Dict[str, Any]]:
        docs = (
            self._user_ref(user_id)
            .collection("sessions")
            .document(session_id)
            .collection("messages")
            .order_by("timestamp", direction=firestore.Query.DESCENDING)
            .limit(limit)
            .stream()
        )
        items = [d.to_dict() for d in docs]
        items.reverse()
        return items

    def add_memory(self, user_id: str, fact: str, category: str = "general") -> str:
        doc_ref = self._user_ref(user_id).collection("memories").document()
        doc_ref.set(
            {
                "memory_id": doc_ref.id,
                "fact": fact,
                "category": category,
                "created_at": utc_now_iso(),
            }
        )
        return doc_ref.id

    def list_memories(self, user_id: str, limit: int = 30) -> List[Dict[str, Any]]:
        docs = (
            self._user_ref(user_id)
            .collection("memories")
            .order_by("created_at", direction=firestore.Query.DESCENDING)
            .limit(limit)
            .stream()
        )
        return [d.to_dict() for d in docs]

    def delete_memory(self, user_id: str, memory_id: str) -> None:
        self._user_ref(user_id).collection("memories").document(memory_id).delete()

    def save_verified_phone(self, user_id: str, phone_number: str) -> None:
        self._user_ref(user_id).set(
            {
                "phone_number": phone_number,
                "phone_consent_granted": True,
                "updated_at": utc_now_iso(),
            },
            merge=True,
        )

    def get_user_profile(self, user_id: str) -> Dict[str, Any]:
        snap = self._user_ref(user_id).get()
        return snap.to_dict() if snap.exists else {}

    def register_fcm_token(self, user_id: str, fcm_token: str) -> None:
        self._user_ref(user_id).set({"fcm_token": fcm_token, "updated_at": utc_now_iso()}, merge=True)

    def create_task(self, task: TaskRecord) -> None:
        self.db.collection("tasks").document(task.task_id).set(task.model_dump())

    def get_task(self, task_id: str, user_id: str) -> Optional[TaskRecord]:
        snap = self.db.collection("tasks").document(task_id).get()
        if not snap.exists:
            return None
        data = snap.to_dict()
        if data.get("user_id") != user_id:
            return None
        return TaskRecord(**data)

    def update_task(self, task_id: str, updates: Dict[str, Any]) -> None:
        updates["updated_at"] = utc_now_iso()
        self.db.collection("tasks").document(task_id).update(updates)

    def list_user_tasks(self, user_id: str, limit: int = 25) -> List[TaskRecord]:
        docs = (
            self.db.collection("tasks")
            .where("user_id", "==", user_id)
            .order_by("created_at", direction=firestore.Query.DESCENDING)
            .limit(limit)
            .stream()
        )
        return [TaskRecord(**d.to_dict()) for d in docs]

    def get_interrupted_running_tasks(self) -> List[TaskRecord]:
        """Used on server startup to recover tasks interrupted during container restart."""
        docs = (
            self.db.collection("tasks")
            .where("state", "in", [TaskState.QUEUED.value, TaskState.RUNNING.value])
            .stream()
        )
        return [TaskRecord(**d.to_dict()) for d in docs]

    def write_audit_log(self, user_id: str, event: str, metadata: Dict[str, Any]) -> None:
        self._user_ref(user_id).collection("audit_logs").document().set(
            {
                "event": event,
                "metadata": metadata,
                "timestamp": utc_now_iso(),
            }
        )

    def delete_all_user_data(self, user_id: str) -> None:
        user_ref = self._user_ref(user_id)
        for subcol in ["memories", "audit_logs"]:
            for doc in user_ref.collection(subcol).stream():
                doc.reference.delete()
        for session in user_ref.collection("sessions").stream():
            for msg in session.reference.collection("messages").stream():
                msg.reference.delete()
            session.reference.delete()
        for task_doc in self.db.collection("tasks").where("user_id", "==", user_id).stream():
            task_doc.reference.delete()
        user_ref.delete()
