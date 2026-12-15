"""
Temporary local attachment storage (free replacement for Cloud/Firebase Storage).

Files live under UPLOAD_DIR (default /tmp/astra_uploads)/<user-key>/<attachment_id>.
They are deleted when the task that used them ends, or after UPLOAD_MAX_AGE_HOURS
(default 24h) by the periodic purge. Nothing is ever uploaded to cloud storage.
Note: an HF Space restart wipes /tmp, which is acceptable for temporary files.
"""
import hashlib
import os
import re
import time
import uuid
from pathlib import Path
from typing import List, Optional

_SAFE_NAME = re.compile(r"[^A-Za-z0-9._-]+")
_ID_PATTERN = re.compile(r"^[0-9a-f]{32}_[A-Za-z0-9._-]{1,100}$")


class LocalAttachmentStore:
    def __init__(self, base_dir: str, max_age_hours: int = 24) -> None:
        self.base_dir = Path(base_dir)
        self.max_age_seconds = max_age_hours * 3600
        self.base_dir.mkdir(parents=True, exist_ok=True)
        os.chmod(self.base_dir, 0o700)

    @staticmethod
    def _user_key(user_id: str) -> str:
        # Firebase uids are safe, but never trust them as raw path segments.
        return hashlib.sha256(user_id.encode("utf-8")).hexdigest()[:32]

    @staticmethod
    def _safe_filename(filename: Optional[str]) -> str:
        name = os.path.basename(filename or "file")
        name = _SAFE_NAME.sub("_", name).strip("._") or "file"
        return name[:100]

    def _user_dir(self, user_id: str) -> Path:
        return self.base_dir / self._user_key(user_id)

    def path_for(self, user_id: str, attachment_id: str) -> Optional[Path]:
        """Resolve an attachment path; returns None for invalid ids or other users' files."""
        if not _ID_PATTERN.match(attachment_id or ""):
            return None
        path = self._user_dir(user_id) / attachment_id
        return path if path.is_file() else None

    def save(self, user_id: str, filename: Optional[str], content: bytes) -> str:
        attachment_id = f"{uuid.uuid4().hex}_{self._safe_filename(filename)}"
        user_dir = self._user_dir(user_id)
        user_dir.mkdir(parents=True, exist_ok=True)
        path = user_dir / attachment_id
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "wb") as fh:
            fh.write(content)
        return attachment_id

    def delete(self, user_id: str, attachment_id: str) -> bool:
        path = self.path_for(user_id, attachment_id)
        if not path:
            return False
        try:
            path.unlink()
            return True
        except FileNotFoundError:
            return False

    def delete_many(self, user_id: str, attachment_ids: List[str]) -> int:
        return sum(1 for aid in attachment_ids if self.delete(user_id, aid))

    def delete_all_for_user(self, user_id: str) -> int:
        user_dir = self._user_dir(user_id)
        if not user_dir.is_dir():
            return 0
        count = 0
        for p in user_dir.iterdir():
            if p.is_file():
                p.unlink(missing_ok=True)
                count += 1
        try:
            user_dir.rmdir()
        except OSError:
            pass
        return count

    def purge_expired(self, now: Optional[float] = None) -> int:
        now = now if now is not None else time.time()
        removed = 0
        if not self.base_dir.is_dir():
            return 0
        for user_dir in self.base_dir.iterdir():
            if not user_dir.is_dir():
                continue
            for p in user_dir.iterdir():
                try:
                    if p.is_file() and now - p.stat().st_mtime > self.max_age_seconds:
                        p.unlink()
                        removed += 1
                except FileNotFoundError:
                    continue
            try:
                user_dir.rmdir()  # only succeeds when empty
            except OSError:
                pass
        return removed

    def describe(self, user_id: str, attachment_id: str) -> Optional[str]:
        path = self.path_for(user_id, attachment_id)
        if not path:
            return None
        original = attachment_id.split("_", 1)[1]
        summary = f"Attachment '{original}' ({path.stat().st_size} bytes)"
        if original.lower().endswith(".txt"):
            try:
                summary += ":\n" + path.read_text(encoding="utf-8", errors="replace")[:4000]
            except OSError:
                pass
        return summary
