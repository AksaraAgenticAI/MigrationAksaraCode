# Aksara Universal Gateway — Telegram transport

This PR contains only the Telegram text adapter, not full autonomous-agent parity. No Android source, Web Brain, APK workflow, Linux, Studio, or protected literature has been changed.

## Configure after contract CI passes
1. Create a dedicated private bot with Telegram BotFather. Disable group joining.
2. In a separate Netlify branch deployment of this code, set Functions-scoped secrets: AKSARA_TELEGRAM_ENABLED=true, AKSARA_TELEGRAM_OWNER_ID (numeric private account ID), AKSARA_TELEGRAM_WEBHOOK_SECRET (32–256 URL-safe random characters). Never paste secrets into commits, URLs or chats. Optionally set AKSARA_TELEGRAM_MEMORY_KEY to a randomly generated 32-byte hex key. Native Gemini credentials must be configured in the same deployment.
3. Using Telegram's official setWebhook HTTPS API, set url to the actual branch-deploy origin plus /.netlify/functions/aksara-telegram, secret_token to the matching secret, allowed_updates to ["message"], max_connections to 1. Do not place the bot token in a browser history or log.
4. Test /start, /status, a text question, /memory on, a follow-up, and /reset. Verify a different account and a group cannot receive an answer. Inspect getWebhookInfo for delivery errors.
5. To disable, remove the webhook and set AKSARA_TELEGRAM_ENABLED=false.

## Scope and limitations
Authenticated owner only, private chats, explicit memory opt-in, AES-256-GCM encrypted history, eight messages, no cross-platform sync, no file/media support, no remote shell or device actions. Telegram bot chats are not end-to-end encrypted; content goes to Telegram, Netlify and native Gemini. No persistent conversation history if memory is off. /reset erases the current stored Telegram history, not Telegram's own messages or provider retention. A bounded watermark is claimed before inference to avoid replay; a crash after claim can lose that update and requires a new message. Configure max_connections=1; concurrent stale writes are rejected. Direct webhook reply is best effort (Telegram does not return a sendMessage result to the function). No background task or scheduler included. No real webhook or provider tests performed by this source commit. Shared Android memory remains untouched.
