import logging
import time
from app.security import EphemeralOtpVault, SensitiveDataRedactionFilter


def test_ephemeral_otp_vault_encrypts_and_consumes_once():
    vault = EphemeralOtpVault()
    vault.store_otp("task_101", "user_alpha", "849201", ttl_seconds=60)

    # Wrong user cannot access OTP
    assert vault.consume_otp("task_101", "user_attacker") is None

    # Legitimate user retrieves OTP once
    assert vault.consume_otp("task_101", "user_alpha") == "849201"

    # Second read returns None (wiped immediately after single consumption)
    assert vault.consume_otp("task_101", "user_alpha") is None


def test_ephemeral_otp_vault_expires():
    vault = EphemeralOtpVault()
    vault.store_otp("task_102", "user_alpha", "112233", ttl_seconds=1)
    time.sleep(1.1)
    assert vault.consume_otp("task_102", "user_alpha") is None


def test_log_redaction_strips_otp_and_tokens():
    log_filter = SensitiveDataRedactionFilter()
    record = logging.LogRecord(
        name="astra",
        level=logging.INFO,
        pathname=__file__,
        lineno=10,
        msg="Submitting otp: 998877 with Bearer eyJhbGciOiJSUzI1NiJ9.secret",
        args=(),
        exc_info=None,
    )
    log_filter.filter(record)
    assert "998877" not in record.msg
    assert "eyJhbGciOiJSUzI1NiJ9" not in record.msg
    assert "[REDACTED_OTP]" in record.msg
    assert "[REDACTED_TOKEN]" in record.msg
