#!/usr/bin/python3
"""A fake Samsung TV for the vivac-tv gates: HTTP (device info, applications,
UPnP volume) and the remote websocket on one port, plain or TLS.

fake-tv.py PORTFILE LOG STATE [CERT KEY]
STATE is a JSON file the test edits while it runs: power, volume, mute,
visible (the app id in front), token (given on pairing). Every request the
TV gets is written to LOG, one line each: "GET path", "POST path", "WS path"
and "FRAME json".
"""
import base64
import hashlib
import json
import ssl
import struct
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

portfile, logfile, statefile = sys.argv[1:4]
APPS = {"111299001912": "YouTube", "3201907018807": "Netflix"}


def state():
    return json.load(open(statefile))


def log(line):
    with open(logfile, "a") as f:
        f.write(line + "\n")


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def send(self, body, code=200):
        data = body.encode()
        self.send_response(code)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        log(f"GET {self.path}")
        st = state()
        if self.headers.get("Upgrade", "").lower() == "websocket":
            return self.websocket(st)
        if self.path == "/api/v2/":
            return self.send(json.dumps({"device": {"PowerState": st["power"], "name": "65&quot; Neo QLED",
                             "modelName": "TQ65QN73HAUXXC", "resolution": "3840x2160", "networkType": "wireless"}}))
        if self.path.startswith("/api/v2/applications/"):
            app = self.path.rsplit("/", 1)[1]
            if app in APPS:
                return self.send(json.dumps({"id": app, "name": APPS[app], "running": st.get("visible") == app,
                                             "visible": st.get("visible") == app}))
            return self.send('{"code":404,"message":"Not found error.","status":404}', 404)
        self.send("", 404)

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(n).decode()
        log(f"POST {self.path}")
        if self.path == "/upnp/control/RenderingControl1":
            st = state()
            action = self.headers["SOAPACTION"].strip('"').rsplit("#", 1)[1]
            value = st["volume"] if action == "GetVolume" else int(st["mute"])
            tag = "CurrentVolume" if action == "GetVolume" else "CurrentMute"
            return self.send(f"<s:Envelope><s:Body><u:{action}Response><{tag}>{value}</{tag}></u:{action}Response></s:Body></s:Envelope>")
        self.send("{}")

    def websocket(self, st):
        log(f"WS {self.path}")
        key = self.headers["Sec-WebSocket-Key"]
        accept = base64.b64encode(hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
        self.wfile.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                          f"Sec-WebSocket-Accept: {accept}\r\n\r\n").encode())
        event = json.dumps({"event": "ms.channel.connect", "data": {"token": st.get("token", "")}}).encode()
        self.wfile.write(bytes([0x81, len(event)]) + event)
        self.wfile.flush()
        while True:
            head = self.rfile.read(2)
            if len(head) < 2 or head[0] & 0x0F == 8:
                break
            n = head[1] & 0x7F
            if n == 126:
                n = struct.unpack(">H", self.rfile.read(2))[0]
            mask = self.rfile.read(4)
            data = bytes(b ^ mask[i % 4] for i, b in enumerate(self.rfile.read(n)))
            log(f"FRAME {data.decode()}")
        self.close_connection = True


server = ThreadingHTTPServer(("127.0.0.1", 0), H)
if len(sys.argv) > 5:
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(sys.argv[4], sys.argv[5])
    server.socket = ctx.wrap_socket(server.socket, server_side=True)
open(portfile, "w").write(str(server.server_address[1]))
server.serve_forever()
