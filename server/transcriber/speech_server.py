#!/usr/bin/env python3
"""Speech to text over HTTP, for PinePods (the podcast server) on the same PC.

Serves the part of OpenAI's API that PinePods uses: POST /v1/audio/transcriptions with a
multipart `file` and an optional `language`, answered as `verbose_json`. Requests run one at
a time. The model leaves the GPU when it has been idle, so Ollama gets the memory back.
"""

import argparse
import gc
import io
import json
import logging
import threading
import time
from email.parser import BytesParser
from email.policy import HTTP
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import transcribe

MAX_BODY_BYTES = 64 * 1024 * 1024

log = logging.getLogger("voice-speech")


class Speech:
    def __init__(self, idle_seconds: float, load=transcribe.load_model):
        self.idle_seconds = idle_seconds
        self.load = load
        self.lock = threading.Lock()
        self.last_used = 0.0

    def transcribe(self, audio: bytes, language: str | None) -> dict:
        with self.lock:
            try:
                segments, info = self.load().transcribe(io.BytesIO(audio), language=language, vad_filter=True)
                parts = [{"start": s.start, "end": s.end, "text": s.text.strip()} for s in segments]
            finally:
                self.last_used = time.monotonic()
        return {
            "text": " ".join(p["text"] for p in parts),
            "language": info.language,
            "duration": info.duration,
            "segments": parts,
        }

    def unload_if_idle(self) -> bool:
        with self.lock:
            if transcribe._model is None or time.monotonic() - self.last_used < self.idle_seconds:
                return False
            transcribe._model = None
            gc.collect()
            return True


def read_form(content_type: str, body: bytes) -> dict[str, bytes]:
    head = f"Content-Type: {content_type}\r\n\r\n".encode("latin-1")
    message = BytesParser(policy=HTTP).parsebytes(head + body)
    if not message.is_multipart():
        raise ValueError("expected multipart/form-data")
    return {
        part.get_param("name", header="content-disposition"): part.get_payload(decode=True)
        for part in message.iter_parts()
    }


def make_handler(speech: Speech):
    class Handler(BaseHTTPRequestHandler):
        def answer(self, status: int, value: dict) -> None:
            body = json.dumps(value, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def fail(self, status: int, message: str) -> None:
            self.close_connection = True
            self.answer(status, {"error": {"message": message}})

        def do_GET(self) -> None:
            if self.path == "/health":
                self.answer(200, {"status": "ok"})
            else:
                self.fail(404, "not found")

        def do_POST(self) -> None:
            if self.path != "/v1/audio/transcriptions":
                return self.fail(404, "not found")
            try:
                length = int(self.headers.get("Content-Length", ""))
            except ValueError:
                return self.fail(411, "Content-Length is required")
            if not 0 < length <= MAX_BODY_BYTES:
                return self.fail(413, "the audio is too large")
            try:
                form = read_form(self.headers.get("Content-Type", ""), self.rfile.read(length))
                audio = form["file"]
            except (KeyError, ValueError):
                return self.fail(400, "send the audio as the multipart field 'file'")
            language = form.get("language", b"").decode("utf-8", "replace").strip() or None
            started = time.monotonic()
            try:
                result = speech.transcribe(audio, language)
            except Exception:
                log.exception("transcription failed")
                return self.fail(500, "transcription failed")
            log.info("transcribed %.0fs of audio in %.0fs", result["duration"], time.monotonic() - started)
            self.answer(200, result)

        def log_message(self, *args) -> None:
            pass

    return Handler


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8178)
    parser.add_argument("--idle-unload", type=float, default=120, help="seconds before the model leaves the GPU")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")

    speech = Speech(args.idle_unload)

    def unload_loop() -> None:
        while True:
            time.sleep(15)
            if speech.unload_if_idle():
                log.info("model unloaded")

    threading.Thread(target=unload_loop, daemon=True).start()
    log.info("listening on %s:%d", args.host, args.port)
    ThreadingHTTPServer((args.host, args.port), make_handler(speech)).serve_forever()


if __name__ == "__main__":
    main()
