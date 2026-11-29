"""Capture the synthetic model request and response bodies without forwarding any incoming headers."""
import json
import os
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, build_opener, ProxyHandler

root = Path(os.environ['QA_EVIDENCE']) / 'wire'
root.mkdir(exist_ok=True)
backend = 'http://127.0.0.1:18544/v1/chat/completions'

class Capture(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        if self.path not in ('/v1/models','/health'):
            self.send_error(404)
            return
        try:
            with build_opener(ProxyHandler({})).open('http://127.0.0.1:18544'+self.path,timeout=8) as upstream:
                body = upstream.read()
                self.send_response(upstream.status)
        except OSError:
            self.send_error(502)
            return
        self.send_header('Content-Type','application/json')
        self.send_header('Content-Length',str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if self.path != '/v1/chat/completions':
            self.send_error(404)
            return
        size = int(self.headers.get('Content-Length', '0'))
        if not 0 < size < 4_000_000:
            self.send_error(413)
            return
        request = self.rfile.read(size)
        entry = root / (str(time.time_ns()) + '-' + uuid.uuid4().hex[:12])
        entry.mkdir()
        (entry / 'request.json').write_bytes(request)
        begin = time.monotonic()
        try:
            call = Request(backend, data=request, headers={'Content-Type':'application/json'})
            try:
                response = build_opener(ProxyHandler({})).open(call, timeout=int(os.environ['QA_WIRE_READ_TIMEOUT']))
            except HTTPError as error:
                response = error
            with response:
                status, body = response.status, response.read()
        except OSError as error:
            status, body = 502, json.dumps({'error': {'message': type(error).__name__}}).encode()
        (entry / 'response.json').write_bytes(body)
        (entry / 'transport.json').write_text(json.dumps({'upstreamStatus':status, 'elapsedSeconds':round(time.monotonic()-begin,2)}))
        self.send_response(status)
        self.send_header('Content-Type','application/json')
        self.send_header('Content-Length',str(len(body)))
        self.end_headers()
        try:
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

ThreadingHTTPServer(('127.0.0.1',18546),Capture).serve_forever()
