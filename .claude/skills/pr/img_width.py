#!/usr/bin/env python3
"""Rewrite uploaded markdown images in a PR body as fixed-width <img> tags.

Usage: img_width.py <pr-number> [width]

Only touches images hosted on GitHub's attachment store; videos and other
links are left as they are.
"""
import html
import re
import subprocess
import sys
import tempfile

PATTERN = re.compile(
    r"!\[([^\]]*)\]\((https://github\.com/user-attachments/assets/[^)\s]+)\)"
)


def convert(body: str, width: int) -> str:
    def repl(match: re.Match) -> str:
        alt = html.escape(match.group(1), quote=True)
        return f'<img width="{width}" alt="{alt}" src="{match.group(2)}" />'

    return PATTERN.sub(repl, body)


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    pr = sys.argv[1]
    width = int(sys.argv[2]) if len(sys.argv) > 2 else 270

    body = subprocess.run(
        ["gh", "pr", "view", pr, "--json", "body", "--jq", ".body"],
        check=True, capture_output=True, text=True,
    ).stdout.rstrip("\n")

    new_body = convert(body, width)
    if new_body == body:
        print("No uploaded markdown images to convert.")
        return 0

    with tempfile.NamedTemporaryFile("w", suffix=".md", delete=False) as f:
        f.write(new_body)
        path = f.name
    subprocess.run(["gh", "pr", "edit", pr, "--body-file", path], check=True)
    print(f"Converted {len(PATTERN.findall(body))} image(s) to width {width}.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
