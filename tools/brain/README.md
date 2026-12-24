# opensro-brain

An LLM commander for the OpenSRO mobile bot. The bot keeps doing moment-to-moment play; the LLM decides what to
hunt, where, when to move on, how to react to failures, and (if you allow it) drives single actions and chat.

```
app (WebView + NIX bot) <-HTTP, token-> opensro-brain <-ACP-> Claude Code / Codex / opencode / Gemini
                                                      \-HTTP-> OpenAI-compatible or Anthropic endpoints
```

## Pair

In the app: **Bot → LLM commander → Control API** on, then **Allow actions** (and **Hands** / **Chat** if wanted),
type a **Goal**, and **Copy pairing**. The control API listens on this phone only unless "Reachable from other
devices" is on.

## Run

```
cd tools/brain && npm install
node brain.mjs --url http://127.0.0.1:8765 --token TOKEN --check          # test the pairing
node brain.mjs --url ... --token ... --provider claude,codex,opencode      # command, with fallbacks
node brain.mjs --url ... --token ... --once --ask "find a better spot"     # one turn
```

Providers are tried in order; one that fails (quota, crash, timeout) rests 10 minutes. Built in: `claude`, `codex`,
`opencode`, `gemini` (ACP), `anthropic`, `openai`, `openrouter`, `deepseek`, `ollama` (HTTP). Copy
`brain.config.example.json` to `brain.config.json` to set models, keys (by env var name) and your own providers.

## Use the tools from any MCP client

`mcp.mjs` is a plain stdio MCP server: `SRO_URL=... SRO_TOKEN=... node mcp.mjs`.

## When it thinks

It sleeps while the bot hunts normally and wakes on: entering the game, a goal change, the bot stopping, a death,
recovery giving up, a whisper, a long idle or no-XP stretch, and a routine review (15 min). A hands task that ends with
`CONTINUE` keeps a short loop. Every decision is noted in the app feed.

## Safety

ACP agents work in `workspace/` with no file or terminal access; permission requests are granted only for the opensro
tools. The bot refuses anything the panel switches do not allow; trade, drop, alchemy, the Item Mall and the stall are
not exposed. The token never leaves your devices.
