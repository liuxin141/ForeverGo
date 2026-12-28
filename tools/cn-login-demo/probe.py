#!/usr/bin/env python3
"""Standalone Battle.net Game Service (BGS) web-auth probe, aimed at the China (CN) login host.

It replays the same handshake as the app's BgsClient.kt (protocol adapted from Scuffle, MIT):

  1. TLS to <host>:1119
  2. ConnectionService.Connect           -> client id
  3. AuthenticationService.Logon (web)   -> web_auth_url notification
  4. optionally GET the sign-in URL to see whether the CN login page answers

Usage:
  python probe.py                          # CN host + US control host
  python probe.py cn.actual.battlenet.com.cn
  python probe.py --build 71619 --locale zhCN --check-url cn.actual.battlenet.com.cn

No account, password or ticket is used; nothing is stored.
"""
import argparse
import json
import socket
import ssl
import struct
import sys
import time
import urllib.request

CONNECTION_SERVICE = 0x65446991
AUTHENTICATION_SERVICE = 0xC02F8216
AUTHENTICATION_LISTENER = 0x9DA8116B
RESPONSE_SERVICE = 254
WOW_TITLE = 0x576F57
DEFAULT_BUILD = 71619  # CN WoW Forever 1.60.1.71619 (.build.info Version)
DEFAULT_LOCALE = "zhCN"


# --- minimal protobuf -------------------------------------------------------

def varint(v):
    out = bytearray()
    while v & ~0x7F:
        out.append((v & 0x7F) | 0x80)
        v >>= 7
    out.append(v & 0x7F)
    return bytes(out)


def tag(num, wire):
    return varint((num << 3) | wire)


def f_int(num, v):
    return tag(num, 0) + varint(v & 0xFFFFFFFFFFFFFFFF)


def f_bytes(num, b):
    return tag(num, 2) + varint(len(b)) + b


def f_text(num, s):
    return f_bytes(num, s.encode("utf-8"))


def f_fixed32(num, v):
    return tag(num, 5) + struct.pack("<I", v & 0xFFFFFFFF)


def parse(data):
    fields, i = [], 0

    def rd_varint():
        nonlocal i
        v = 0
        for shift in range(0, 70, 7):
            b = data[i]
            i += 1
            v |= (b & 0x7F) << shift
            if not b & 0x80:
                return v
        raise ValueError("bad varint")

    while i < len(data):
        t = rd_varint()
        num, wire = t >> 3, t & 7
        if wire == 0:
            fields.append((num, wire, rd_varint()))
        elif wire == 1:
            fields.append((num, wire, data[i:i + 8]))
            i += 8
        elif wire == 2:
            n = rd_varint()
            fields.append((num, wire, data[i:i + n]))
            i += n
        elif wire == 5:
            fields.append((num, wire, struct.unpack("<I", data[i:i + 4])[0]))
            i += 4
        else:
            raise ValueError("wire type %d" % wire)
    return fields


def get_int(fields, num, default=0):
    for n, w, v in fields:
        if n == num:
            return v if w == 0 else default
    return default


def get_fixed32(fields, num, default=0):
    for n, w, v in fields:
        if n == num and w == 5:
            return v
    return default


def get_bytes(fields, num):
    for n, w, v in fields:
        if n == num and w == 2:
            return v
    return None


# --- BGS client -------------------------------------------------------------

class Bgs:
    def __init__(self, host, timeout=15):
        self.host = host
        self.token = 0
        self.client_id = None
        raw = socket.create_connection((host, 1119), timeout=timeout)
        ctx = ssl.create_default_context()
        self.sock = ctx.wrap_socket(raw, server_hostname=host)
        self.sock.settimeout(timeout)

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass

    def _recv_exact(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise EOFError("connection closed")
            buf += chunk
        return buf

    def _read_packet(self):
        prefix = self._recv_exact(2)
        hlen = (prefix[0] << 8) | prefix[1]
        if not (1 <= hlen <= 8192):
            raise ValueError("bad header size %d" % hlen)
        header = parse(self._recv_exact(hlen))
        blen = get_int(header, 5)
        body = parse(self._recv_exact(blen)) if blen else []
        return dict(
            service=get_int(header, 1),
            service_hash=get_fixed32(header, 11),
            method=get_int(header, 2),
            token=get_int(header, 3),
            status=get_int(header, 6),
            body=body,
        )

    def _send(self, service, method, body):
        self.token += 1
        tok = self.token
        header = f_int(1, 0) + f_int(2, method) + f_int(3, tok) + f_int(5, len(body)) + f_fixed32(11, service)
        if self.client_id is not None:
            header += f_bytes(13, self.client_id)
        self.sock.sendall(struct.pack(">H", len(header)) + header + body)
        return tok

    def call(self, service, method, body):
        tok = self._send(service, method, body)
        for _ in range(64):
            pkt = self._read_packet()
            if pkt["service"] == RESPONSE_SERVICE:
                if pkt["token"] != tok:
                    raise ValueError("token mismatch")
                if pkt["status"]:
                    raise RuntimeError("RPC status %d" % pkt["status"])
                return pkt["body"]
        raise ValueError("no response")

    def connect(self):
        version = f_int(1, 8) + f_int(2, 1) + f_int(3, 0) + f_text(4, "8.1.0")
        protocol = f_int(1, 3) + f_int(2, 18) + f_int(3, 2) + f_text(4, "3.18.2-dd0d4dc339")
        sdk = f_text(1, "BGS C++ SDK") + f_bytes(2, version) + f_bytes(3, protocol)
        resp = self.call(CONNECTION_SERVICE, 1, f_int(3, 1) + f_bytes(5, sdk))
        self.client_id = get_bytes(resp, 9)
        return len(self.client_id or b"")

    def web_challenge(self, device_json, build, locale, platform="WinA"):
        # options is itself a message: field 10 holds {3: device_json}.
        options = f_bytes(3, device_json)
        req = f_int(1, WOW_TITLE) + f_text(2, platform) + f_text(3, locale) + f_int(4, build) + f_bytes(10, options)
        self.call(AUTHENTICATION_SERVICE, 1, req)
        deadline = time.time() + 30
        for _ in range(4096):
            if time.time() > deadline:
                raise TimeoutError("no web_auth_url before deadline")
            pkt = self._read_packet()
            if pkt["service"] == RESPONSE_SERVICE:
                raise ValueError("unexpected response packet")
            if pkt["service_hash"] == AUTHENTICATION_LISTENER:
                if pkt["method"] == 4:
                    key = get_bytes(pkt["body"], 2) or b""
                    if key != b"web_auth_url":
                        raise RuntimeError("unsupported challenge: %r" % key)
                    return (get_bytes(pkt["body"], 3) or b"").decode("utf-8", "replace")
                if pkt["method"] == 1:
                    raise RuntimeError("logon failure status=%d" % get_int(pkt["body"], 1))
                if pkt["method"] in (2, 3):
                    continue  # login queue
                raise ValueError("unexpected listener method %d" % pkt["method"])
        raise ValueError("too many packets")


def device_json():
    """Same 23 numeric fields the Windows helper sends (device_id.c); fake values are fine for a probe."""
    keys = ["RGKY", "CPGE", "ULNG", "SLNG", "CNME", "UNME", "UTCO", "CARC", "CREV", "CLVL",
            "PMEM", "PSZE", "OVER", "CVRA", "CFTC", "CFTD", "CEFC", "CEFD", "CBRD", "CVEN", "ANME", "ADSC", "MAC"]
    return json.dumps({k: 0x1234 + i for i, k in enumerate(keys)}, separators=(",", ":")).encode()


def check_url(url):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (Linux; Android 16)"})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return "HTTP %d, %d bytes" % (r.status, len(r.read(4096)))
    except Exception as e:  # noqa: BLE001
        return "FAILED %s: %s" % (type(e).__name__, e)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("hosts", nargs="*", default=["cn.actual.battlenet.com.cn", "us.actual.battle.net"])
    ap.add_argument("--build", type=int, default=DEFAULT_BUILD)
    ap.add_argument("--locale", default=DEFAULT_LOCALE)
    ap.add_argument("--platform", default="WinA")
    ap.add_argument("--check-url", action="store_true", help="also GET the sign-in URL")
    args = ap.parse_args()

    for host in args.hosts:
        print("=== %s (build=%d, locale=%s, platform=%s) ===" % (host, args.build, args.locale, args.platform))
        b = None
        try:
            b = Bgs(host)
            print("  TLS ok, cipher=%s" % (b.sock.cipher()[0],))
            print("  connect() clientId bytes: %d" % b.connect())
            url = b.web_challenge(device_json(), args.build, args.locale, args.platform)
            print("  web_auth_url: %s" % url)
            if args.check_url:
                print("  sign-in page: %s" % check_url(url))
        except Exception as e:  # noqa: BLE001
            print("  FAILED: %s: %s" % (type(e).__name__, e))
        finally:
            if b:
                b.close()


if __name__ == "__main__":
    sys.exit(main())
