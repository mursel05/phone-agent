import json
import sys
import urllib.request

try:
    hook = json.load(sys.stdin)
    with open("/root/.phone-agent/headers.json") as file:
        headers = json.load(file)
    event = {
        "event": hook.get("hook_event_name"),
        "session": hook.get("session_id"),
        "background": any(task.get("status") == "running" for task in hook.get("background_tasks") or []),
    }
    request = urllib.request.Request("http://127.0.0.1:8788/event", json.dumps(event).encode(), headers)
    urllib.request.build_opener(urllib.request.ProxyHandler({})).open(request, timeout=5).close()
except (OSError, ValueError):
    pass
