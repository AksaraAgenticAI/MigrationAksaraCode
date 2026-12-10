#!/usr/bin/env python3
"""Fetch provider favicons at build time and package them as Android resources."""
import argparse
import base64
import os
import sys
import urllib.parse
import urllib.request

PROVIDERS = {
    "openai": "https://openai.com",
    "anthropic": "https://www.anthropic.com",
    "deepseek": "https://www.deepseek.com",
    "mistral": "https://mistral.ai",
    "gemini": "https://gemini.google.com",
    "groq": "https://groq.com",
    "workers_ai": "https://www.cloudflare.com",
    "openrouter": "https://openrouter.ai",
    "sealion": "https://sea-lion.ai",
    "crowllm": "https://crowllm.com",
    "apisfreellm": "https://apisfreellm.com",
    "kilo": "https://kilo.ai",
    "ovhcloud": "https://www.ovhcloud.com",
    "pollinations": "https://pollinations.ai",
    "grexlabs": "https://www.grexlabs.in",
    "llmfaucet": "https://llmfaucet.dev",
    "ai_horde": "https://stablehorde.net",
}
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
TRANSPARENT_PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/p7sAAAAASUVORK5CYII=")

def fetch_icon(site):
    query = urllib.parse.urlencode({"domain_url": site, "sz": "128"})
    request = urllib.request.Request(
        "https://www.google.com/s2/favicons?" + query,
        headers={"User-Agent": "AksaraAI-ProviderIcon-Build/1.0"},
    )
    with urllib.request.urlopen(request, timeout=15) as response:
        data = response.read(512 * 1024 + 1)
    if len(data) > 512 * 1024 or not data.startswith(PNG_SIGNATURE):
        raise ValueError("favicon service returned a non-PNG or oversized asset")
    return data

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    drawable = os.path.join(args.output, "drawable-nodpi")
    values = os.path.join(args.output, "values")
    os.makedirs(drawable, exist_ok=True)
    os.makedirs(values, exist_ok=True)
    availability = []
    failures = []
    for provider, site in PROVIDERS.items():
        target = os.path.join(drawable, "provider_" + provider + ".png")
        try:
            data = fetch_icon(site)
            available = True
            print("Bundled " + provider + ": " + str(len(data)) + " bytes")
        except Exception as error:
            data = TRANSPARENT_PNG
            available = False
            failures.append(provider + ": " + str(error))
            print("WARNING: " + provider + " favicon unavailable: " + str(error), file=sys.stderr)
        with open(target, "wb") as file:
            file.write(data)
        availability.append(
            '    <bool name="provider_favicon_' + provider + '">' +
            ("true" if available else "false") + "</bool>"
        )
    xml = "<resources>\n" + "\n".join(availability) + "\n</resources>\n"
    with open(os.path.join(values, "provider_favicon_availability.xml"), "w", encoding="utf-8") as file:
        file.write(xml)
    print("Bundled " + str(len(PROVIDERS) - len(failures)) + "/" + str(len(PROVIDERS)) + " provider favicons")
    if failures:
        print("\n".join(failures), file=sys.stderr)

if __name__ == "__main__":
    main()
