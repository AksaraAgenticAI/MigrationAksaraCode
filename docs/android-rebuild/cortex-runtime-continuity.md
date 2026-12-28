# Cortex runtime continuity QA

> **Historical record.** Forge still reads this file, so it stays here, but it is not updated. Font sizes and package notes below are from that time. The source code and [Features](../FEATURES.md) decide what is true.

- Service is Cortex-only via manifest and startup flag. User-visible specialUse foreground session; no permanent wakelock, no automatic boot restart. Stop terminates the terminal session, not an unrelated chat request. Android may still kill the app.
- Terminal state is process-owned and retained across activity recreation. Verify background/resume and notification Stop on device.
- Terminal font matches 10sp footer. Go omitted from default packages and Doctor, existing Go removal is optional via APT review. GNU Coreutils and patched glibc remain protected.
- Reapply upstream linker/symlink maintenance and use rootfs tmp for C diagnostic. Test compile, link and execute separately; C failure cause is not yet confirmed.
- QA package IDs and ephemeral signing remain unchanged. No changes to main, Today navigation or Agentic integration.
