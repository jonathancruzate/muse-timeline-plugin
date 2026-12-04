#!/usr/bin/env python3
"""Drive the Fold8 via the Device Assistance HA command lane
(device phone-6e38847f). Secrets are read from their files at
runtime and never printed: the HA relay secret authenticates the
enqueue/status calls, and the Timeline upload token is only ever
passed as the screen_text payload (the app reports back only a
character count)."""
import json
import sys
import time
import urllib.request
import urllib.error

HA = "http://127.0.0.1:8123"
DEVICE = "phone-6e38847f"
HA_SECRET_FILE = "/home/hatch/homeassistant/config/muse_device_assistance_token.txt"
UPLOAD_TOKEN_FILE = ("/home/hatch/workspace/custom-connectors/"
                     "custom.google-maps-timeline/hidden_files/upload-token.txt")


def ha_secret():
    with open(HA_SECRET_FILE) as f:
        return f.read().strip()


def enqueue(template, args, ttl_ms=300000):
    body = json.dumps({
        "template": template,
        "args": args,
        "device": DEVICE,
        "ttl_ms": ttl_ms,
    }).encode()
    req = urllib.request.Request(
        HA + "/phone-bridge/enqueue?secret=" + ha_secret(),
        data=body, headers={"Content-Type": "application/json"},
        method="POST")
    with urllib.request.urlopen(req, timeout=15) as resp:
        payload = json.loads(resp.read())
    return payload["command"]["id"]


def wait_result(cid, timeout_s=120):
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        req = urllib.request.Request(
            HA + "/phone-bridge/command-status?secret=" + ha_secret()
            + "&id=" + cid)
        with urllib.request.urlopen(req, timeout=15) as resp:
            rec = json.loads(resp.read())
        if rec.get("state") in ("done", "failed", "error"):
            return rec
        time.sleep(2)
    return {"state": "timeout", "id": cid}


def run(template, args, timeout_s=120):
    cid = enqueue(template, args)
    rec = wait_result(cid, timeout_s)
    result = rec.get("result") or {}
    print(json.dumps({
        "template": template,
        "state": rec.get("state"),
        "ok": result.get("ok"),
        "out": result.get("stdout_tail") or result.get("out"),
        "error": result.get("error"),
    }))
    return rec


def main():
    cmd = sys.argv[1]
    if cmd == "status":
        run("screen_status", [])
    elif cmd == "fg":
        run("screen_foreground", [])
    elif cmd == "key":
        run("screen_key", [sys.argv[2]])
    elif cmd == "findtap":
        run("screen_find_tap", sys.argv[2:])
    elif cmd == "tap":
        run("screen_tap", [sys.argv[2], sys.argv[3]])
    elif cmd == "typetoken":
        with open(UPLOAD_TOKEN_FILE) as f:
            token = f.read().strip()
        run("screen_text", [token])
    elif cmd == "launch":
        run("app_launch", [sys.argv[2]])
    elif cmd == "swipe":
        run("screen_swipe", sys.argv[2:7])
    elif cmd == "files":
        run("files_list", sys.argv[2:])
    elif cmd == "shot":
        run("screen_shot", [])
    else:
        print("unknown subcommand", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
