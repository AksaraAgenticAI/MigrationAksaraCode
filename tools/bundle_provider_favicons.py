#!/usr/bin/env python3
"""Fetch provider website favicons at build time and package them as Android resources.

The app never performs favicon network requests. Gradle tracks this task's output,
so icons are fetched once per clean build workspace and reused while up to date.
"""
import argparse
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

PROVIDERS = {
    "gemini": "https://gemini.google.com",
    "groq": "https://groq.com",
    "workers_ai": "https://www.cloudflare.com",
    "openrouter": "https://openrouter.ai",
    "sealion": "https://sea-lion.ai",
    "crowllm": "https://crowllm.com",
    "apisfreellm": "https://apisfreellm.com",
    "kilo": "https://kilo.ai",
    "ai_horde": "https://stablehorde.net",
}

PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"


def fetch_icon(provider, site):
    query = urllib.parse.urlencode({"domain_url": site, "sz": "128"})
    url = "https://www.google.com/s2/favicons?" + query
    request = urllib.request.Request(
        url,
        headers={"User-Agent": "AksaraAI-ProviderIcon-Build/1.0"},
    )
    with urllib.request.urlopen(request, timeout=15) as response:
        data = response.read(512 * 1024 + 1)
    if len(data) > 512 * 1024 or not data.startswith(PNG_SIGNATURE):
        raise ValueError(f"{provider}: favicon service returned a non-PNG or oversized asset")
    return data


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    output = os.path.join(args.output, "drawable-nodpi")
    os.makedirs(output, exist_ok=True)
    failures = []
    for provider, site in PROVIDERS.items():
        target = os.path.join(output, f"provider_{provider}.png")
        try:
            data = fetch_icon(provider, site)
            with open(target, "wb") as file:
                file.write(data)
            print(f"Bundled {provider}: {len(data)} bytes")
        except Exception as error:
            failures.append(f"{provider}: {error}")
            print(f"WARNING: {provider} favicon unavailable: {error}", file=sys.stderr)
    if failures:
        # The app has a built-in native glyph fallback for any absent resource.
        print(f"Bundled {len(PROVIDERS) - len(failures)}/{len(PROVIDERS)} provider favicons")
    else:
        print(f"Bundled all {len(PROVIDERS)} provider favicons")


if __name__ == "__main__":
    main()
