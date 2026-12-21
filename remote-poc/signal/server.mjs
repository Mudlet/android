// Introduces a phone to its paired PC: the PC stays registered, the phone sends its WebRTC offer, the PC answers, and
// the two then talk directly. Only SDP and a MAC pass through here; nothing is logged or stored.
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { randomBytes } from "node:crypto";
import { WebSocketServer } from "ws";

const port = Number(process.env.PORT || 8765);
const host = process.env.HOST || "0.0.0.0";
const pagePath = fileURLToPath(new URL("../phone/index.html", import.meta.url));
const idPattern = /^[A-Za-z0-9_-]{16,64}$/;
const maxMessageBytes = 64 * 1024;

const debug = process.env.DEBUG ? (...args) => console.log(new Date().toISOString(), ...args) : () => {};
const pcs = new Map();    // PC id -> its socket
const phones = new Map(); // session id -> { ws, pcId }

const http = createServer(async (req, res) => {
  if (req.method === "GET" && (req.url === "/" || req.url.startsWith("/?"))) {
    res.writeHead(200, { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" });
    res.end(await readFile(pagePath));
    return;
  }
  res.writeHead(404).end();
});

const wss = new WebSocketServer({ server: http, path: "/ws", maxPayload: maxMessageBytes });

function send(ws, msg) {
  if (ws.readyState === ws.OPEN) {
    ws.send(JSON.stringify(msg));
  }
}

wss.on("connection", (ws) => {
  ws.alive = true;
  ws.on("pong", () => { ws.alive = true; });

  ws.on("message", (data) => {
    let msg;
    try {
      msg = JSON.parse(data);
    } catch {
      return ws.close(1003, "bad json");
    }
    switch (msg.t) {
    case "register": {
      if (!idPattern.test(msg.id ?? "")) {
        return ws.close(1008, "bad id");
      }
      const old = pcs.get(msg.id);
      if (old && old !== ws) {
        old.close(4000, "replaced");
      }
      ws.pcId = msg.id;
      pcs.set(msg.id, ws);
      debug("register", old ? "(replacing)" : "");
      return send(ws, { t: "registered" });
    }
    case "offer": {
      if (!idPattern.test(msg.id ?? "") || typeof msg.sdp !== "string" || typeof msg.mac !== "string") {
        return ws.close(1008, "bad offer");
      }
      const pc = pcs.get(msg.id);
      if (!pc) {
        debug("offer for an offline PC");
        return send(ws, { t: "error", reason: "pc-offline" });
      }
      debug("offer forwarded");
      const sid = randomBytes(12).toString("base64url");
      ws.sid = sid;
      phones.set(sid, { ws, pcId: msg.id });
      return send(pc, { t: "offer", sid, sdp: msg.sdp, mac: msg.mac });
    }
    case "answer":
    case "reject": {
      const phone = phones.get(msg.sid);
      if (!ws.pcId || !phone || phone.pcId !== ws.pcId) {
        return;
      }
      return send(phone.ws, msg.t === "answer" ? { t: "answer", sdp: String(msg.sdp) } : { t: "error", reason: String(msg.reason) });
    }
    default:
      return ws.close(1008, "unknown message");
    }
  });

  ws.on("close", (code, reason) => {
    debug("close", ws.pcId ? "pc" : "phone", code, String(reason));
    if (ws.pcId && pcs.get(ws.pcId) === ws) {
      pcs.delete(ws.pcId);
    }
    if (ws.sid) {
      phones.delete(ws.sid);
    }
  });
});

// Finds PCs whose connection died without a close, so a phone gets "pc-offline" rather than silence
setInterval(() => {
  for (const ws of wss.clients) {
    if (!ws.alive) {
      ws.terminate();
      continue;
    }
    ws.alive = false;
    ws.ping();
  }
}, 30000).unref();

http.listen(port, host, () => {
  console.log(`signal server on http://${host}:${port}/ (WebSocket /ws)`);
});
