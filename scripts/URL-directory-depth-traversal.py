import csv
import json
import re
import time
from urllib.parse import urljoin, urlparse
from bs4 import BeautifulSoup
import requests

BASE_URL = "https://images.linuxcontainers.org/images/debian/"
HEADERS = {"User-Agent": "Mozilla/5.0 (UbuntuBase-Indexer/1.0)"}

visited = set()
records = []


def crawl(url, depth=0):
    if not url.endswith("/"):
        url += "/"

    if url in visited:
        return
    visited.add(url)
    print(f"\n[Depth {depth}] Scanning: {url}")

    try:
        resp = requests.get(url, headers=HEADERS, timeout=15)
        resp.raise_for_status()
    except Exception as e:
        print(f"  [!] Failed {url}: {e}")
        return

    soup = BeautifulSoup(resp.text, "html.parser")
    found_files = 0
    sub_dirs = []

    for link_tag in soup.find_all("a"):
        href = link_tag.get("href", "").strip()
        name = link_tag.text.strip()

        if not href or name == "Parent Directory":
            continue

        raw_full_url = urljoin(url, href)
        parsed = urlparse(raw_full_url)

        # 排除表头排序参数 (?C=N;O=D) 和页内锚点 (#...)
        if parsed.query or parsed.fragment:
            continue

        clean_full_url = f"{parsed.scheme}://{parsed.netloc}{parsed.path}"

        # 只要是位于当前 url 路径下的任何更深层级链接（且未访问过），全部放行
        if not clean_full_url.startswith(url) or clean_full_url == url:
            continue

        is_dir = clean_full_url.endswith("/")
        clean_name = clean_full_url[len(url) :].rstrip("/")

        # 兼容提取修改时间和大小
        last_modified = ""
        size = ""
        parent_tr = link_tag.find_parent("tr")
        if parent_tr:
            cols = parent_tr.find_all("td")
            if len(cols) >= 4:
                last_modified = cols[2].text.strip()
                size = cols[3].text.strip()
        else:
            next_text = (
                link_tag.next_sibling
                if isinstance(link_tag.next_sibling, str)
                else ""
            )
            match = re.search(
                r"(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2})\s+(\S+)", next_text
            )
            if match:
                last_modified = match.group(1)
                size = match.group(2)

        records.append({
            "depth": depth,
            "type": "directory" if is_dir else "file",
            "name": clean_name,
            "last_modified": last_modified,
            "size": size,
            "url": clean_full_url,
        })

        if is_dir:
            sub_dirs.append(clean_full_url)
        else:
            found_files += 1
            print(f"    -> [File | Depth {depth}] {clean_name} ({size})")

    if found_files > 0:
        print(f"  [+] 本目录共提取 {found_files} 个文件")

    # 无条件递归进入当前页面发现的所有子目录，无深度上限
    for dir_url in sub_dirs:
        time.sleep(0.1)
        crawl(dir_url, depth + 1)


if __name__ == "__main__":
    crawl(BASE_URL, depth=0)

    # 去重保存
    unique_records = list({r["url"]: r for r in records}.values())

    with open("ubuntu_base_full_index.json", "w", encoding="utf-8") as f:
        json.dump(unique_records, f, indent=2, ensure_ascii=False)

    file_records = [r for r in unique_records if r["type"] == "file"]
    with open("ubuntu_base_all_files.csv", "w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(
            f,
            fieldnames=["depth", "type", "name", "last_modified", "size", "url"],
        )
        writer.writeheader()
        writer.writerows(file_records)

    max_reached = max((r["depth"] for r in unique_records), default=0)
    print(
        f"\n全量无限制采集完成！最深到达 Depth {max_reached}，共扫描 {len(visited)} 个目录，提取 {len(file_records)} 个独立文件。"
    )
