"""Open a pinned download, retrying what a server or network can recover from by itself."""
import http.client
import time
import urllib.error
import urllib.request

ATTEMPTS = 4


def fetch(url, timeout, consume, sleep=time.sleep):
    """Run consume(response) and repeat it from the start after a temporary failure.

    A missing file, a refused request or a wrong checksum is not temporary and is raised at once.
    """
    for attempt in range(1, ATTEMPTS + 1):
        try:
            with urllib.request.urlopen(url, timeout=timeout) as response:
                return consume(response)
        except (OSError, http.client.HTTPException) as error:
            temporary = not isinstance(error, urllib.error.HTTPError) or error.code in (408, 429) or error.code >= 500
            if not temporary or attempt == ATTEMPTS:
                raise
            print(f"Download failed ({error}); trying again", flush=True)
            sleep(5 * 3 ** (attempt - 1))
