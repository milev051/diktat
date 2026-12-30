"""Kratak, oprezan opis uzroka neuspele transkripcije."""

import datetime
import threading
import time
from collections import deque
from pathlib import Path


LIVE_LOG = Path.home() / "Library/Logs/Diktat-live.log"


class LiveTrace:
    """Vremena prijema, slanja i upisa; bez zvuka, prepisa i API ključa."""

    def __init__(self, session: int, path: Path = LIVE_LOG):
        self.session = session
        self.path = path
        self.started = time.monotonic()
        self._lock = threading.Lock()
        self._recent = deque(maxlen=4)
        self.last_audio = None
        self.first_audio = None
        self.last_response = None
        self.sending_since = None
        self.sent_bytes = 0
        self._last_audio_report = 0.0
        self._last_skip = ""
        self.mark("start")

    def mark(self, kind: str, value=0):
        now = time.monotonic()
        with self._lock:
            if kind == "send_start":
                self.sending_since = now
                return
            if kind == "send_done":
                duration = now - (self.sending_since or now)
                self.sending_since = None
                self.last_audio = now
                if self.first_audio is None:
                    self.first_audio = now
                self.sent_bytes += int(value)
                if now - self._last_audio_report < 1.0 and duration < 0.5:
                    return
                self._last_audio_report = now
                detail = f"{self.sent_bytes // 1024} KB sent, sending {duration:.2f}s"
            elif kind in ("interim", "final"):
                self.last_response = now
                detail = f"{int(value)} characters"
            elif kind == "field_ok":
                self._last_skip = ""
                detail = f"typed {float(value):.2f}s after receipt"
            elif kind == "field_skip":
                detail = str(value)[:90]
                if detail == self._last_skip:
                    return
                self._last_skip = detail
            elif kind == "queue_wait":
                detail = f"waited {float(value):.2f}s"
            elif kind == "socket_lock_wait":
                detail = f"reader held the connection for {float(value):.2f}s"
            else:
                detail = str(value)[:90] if value else ""
            elapsed = now - self.started
            label = {
                "start": "Dictation started",
                "connecting": "Connecting to Gemini",
                "connected": "Gemini connected",
                "tcp_ready": "TCP connected",
                "tls_ready": "TLS ready",
                "websocket_ready": "WebSocket ready",
                "socket_lock_wait": "Local wait for the WebSocket",
                "send_done": "Audio sent",
                "interim": "Interim transcript received",
                "final": "Final transcript received",
                "field_ok": "Typed into the field",
                "field_skip": "Typing into the field skipped",
                "field_final": "Final part sent to the field",
                "queue_wait": "Typing queue delayed",
                "error": "Stream error",
                "end": "Dictation finished",
            }.get(kind, kind)
            line = f"+{elapsed:05.1f}s {label}" + (f": {detail}" if detail else "")
            self._recent.append(line)
            stamp = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            try:
                self.path.parent.mkdir(parents=True, exist_ok=True)
                with self.path.open("a", encoding="utf-8") as fh:
                    fh.write(f"{stamp} sesija {self.session} {line}\n")
            except OSError:
                pass

    def snapshot(self) -> str:
        now = time.monotonic()
        with self._lock:
            if self.sending_since and now - self.sending_since >= 1.5:
                state = f"Audio sending stalled for {now - self.sending_since:.1f}s (network or server)."
            elif self.first_audio and now - (self.last_response or self.first_audio) >= 3.0:
                age = now - (self.last_response or self.first_audio)
                if self.last_audio and now - self.last_audio < 1.5:
                    state = f"Sending audio; no new transcript from Gemini for {age:.1f}s."
                else:
                    state = f"Audio sent; no new transcript from Gemini for {age:.1f}s."
            elif self.last_response:
                state = f"Gemini last responded {now - self.last_response:.1f}s ago."
            else:
                state = "Waiting for the first Gemini response."
            return "\n".join([state, *list(self._recent)[-3:]])


def objasni(error: str) -> str:
    tekst = error.lower()
    if "releasing the microphone" in tekst:
        return "The previous recording is still releasing the microphone; new dictation did not start."
    if "microphone" in tekst:
        return "The microphone gives no audio; check the device and microphone permission."
    if any(s in tekst for s in ("quota", "resource_exhausted", "rate limit", "429", "too many requests")):
        return "Service or quota limit reached; check usage and limits for the selected service."
    if any(s in tekst for s in ("api key", "key is missing", "key not valid", "401", "403")):
        return "The API key is missing or was rejected; check the key and model access."
    if any(s in tekst for s in ("timed out", "connection lost", "connection closed", "closed the connection", "connection is closed", "sending failed")):
        return "The service connection dropped or timed out; a quota problem is not confirmed."
    if "returned no transcript" in tekst:
        return "The service returned no final transcript; check the connection and try again."
    return "Recognition failed; details are below."
