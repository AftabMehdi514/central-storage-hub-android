#!/usr/bin/env python3
"""
Zero-dependency Google Drive .CentralAppStore publisher for GitHub Actions.
Reads CSH_DRIVE_OAUTH_JSON from environment, uploads the built APK/EXE + icon,
computes SHA-256, and updates .CentralAppStore/catalog.json (schema v2).
"""
import hashlib
import json
import mimetypes
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone

DRIVE_API = "https://www.googleapis.com/drive/v3"
DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3"
FOLDER_MIME = "application/vnd.google-apps.folder"
STORE_FOLDER_NAME = ".CentralAppStore"
CATALOG_NAME = "catalog.json"


def http_json(url, method="GET", headers=None, data=None):
    req = urllib.request.Request(url, data=data, method=method, headers=headers or {})
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {e.code} {method} {url}: {body[:500]}")


def refresh_access_token(oauth):
    payload = {
        "client_id": oauth["client_id"],
        "refresh_token": oauth["refresh_token"],
        "grant_type": "refresh_token",
    }
    if oauth.get("client_secret"):
        payload["client_secret"] = oauth["client_secret"]
    encoded = urllib.parse.urlencode(payload).encode("utf-8")
    _, res = http_json(
        "https://oauth2.googleapis.com/token",
        method="POST",
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        data=encoded,
    )
    token = res.get("access_token")
    if not token:
        raise RuntimeError("Failed to refresh Google Drive access_token.")
    return token


def query_first_id(token, q):
    params = urllib.parse.urlencode({"q": q, "fields": "files(id,name)", "pageSize": "1"})
    _, res = http_json(
        f"{DRIVE_API}/files?{params}",
        headers={"Authorization": f"Bearer {token}"},
    )
    files = res.get("files", [])
    return files[0]["id"] if files else None


def ensure_store_folder(token):
    q_tag = f"mimeType = '{FOLDER_MIME}' and trashed = false and appProperties has {{ key='central_app_store' and value='true' }}"
    fid = query_first_id(token, q_tag)
    if fid:
        return fid
    q_name = f"name = '{STORE_FOLDER_NAME}' and mimeType = '{FOLDER_MIME}' and 'root' in parents and trashed = false"
    fid = query_first_id(token, q_name)
    if fid:
        return fid
    meta = json.dumps({
        "name": STORE_FOLDER_NAME,
        "mimeType": FOLDER_MIME,
        "parents": ["root"],
        "appProperties": {"central_app_store": "true"},
    }).encode("utf-8")
    _, created = http_json(
        f"{DRIVE_API}/files?fields=id",
        method="POST",
        headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
        data=meta,
    )
    return created["id"]


def ensure_subfolder(token, parent_id, name):
    safe = name.replace("'", "\\'")
    q = f"'{parent_id}' in parents and name = '{safe}' and mimeType = '{FOLDER_MIME}' and trashed = false"
    fid = query_first_id(token, q)
    if fid:
        return fid
    meta = json.dumps({
        "name": name,
        "mimeType": FOLDER_MIME,
        "parents": [parent_id],
    }).encode("utf-8")
    _, created = http_json(
        f"{DRIVE_API}/files?fields=id",
        method="POST",
        headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
        data=meta,
    )
    return created["id"]


def find_file_in_folder(token, folder_id, name):
    safe = name.replace("'", "\\'")
    q = f"'{folder_id}' in parents and name = '{safe}' and trashed = false"
    return query_first_id(token, q)


def download_json(token, file_id):
    req = urllib.request.Request(
        f"{DRIVE_API}/files/{file_id}?alt=media",
        headers={"Authorization": f"Bearer {token}"},
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.loads(resp.read().decode("utf-8"))


def upload_file_resumable(token, parent_id, file_path, drive_name, mime_type, existing_file_id=None):
    size = os.path.getsize(file_path)
    if existing_file_id:
        init_url = f"{DRIVE_UPLOAD}/files/{existing_file_id}?uploadType=resumable&fields=id"
        method = "PATCH"
        meta = json.dumps({"name": drive_name}).encode("utf-8")
    else:
        init_url = f"{DRIVE_UPLOAD}/files?uploadType=resumable&fields=id"
        method = "POST"
        meta = json.dumps({"name": drive_name, "parents": [parent_id]}).encode("utf-8")

    init_req = urllib.request.Request(
        init_url,
        data=meta,
        method=method,
        headers={
            "Authorization": f"Bearer {token}",
            "Content-Type": "application/json; charset=UTF-8",
            "X-Upload-Content-Type": mime_type,
            "X-Upload-Content-Length": str(size),
        },
    )
    with urllib.request.urlopen(init_req, timeout=60) as resp:
        upload_url = resp.headers.get("Location")
    if not upload_url:
        raise RuntimeError("Missing resumable upload Location header.")

    with open(file_path, "rb") as f:
        data = f.read()
    put_req = urllib.request.Request(
        upload_url,
        data=data,
        method="PUT",
        headers={
            "Content-Type": mime_type,
            "Content-Length": str(len(data)),
        },
    )
    with urllib.request.urlopen(put_req, timeout=300) as resp:
        result = json.loads(resp.read().decode("utf-8"))
    return result["id"]


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def main():
    if len(sys.argv) < 3:
        print("Usage: publish_to_drive.py <cloud_app.json> <artifact_path>", file=sys.stderr)
        sys.exit(1)

    meta_path = sys.argv[1]
    artifact_path = sys.argv[2]
    if not os.path.isfile(artifact_path):
        raise RuntimeError(f"Built artifact not found: {artifact_path}")

    oauth_raw = os.environ.get("CSH_DRIVE_OAUTH_JSON", "").strip()
    if not oauth_raw:
        raise RuntimeError("Missing CSH_DRIVE_OAUTH_JSON secret in environment.")
    oauth = json.loads(oauth_raw)

    with open(meta_path, "r", encoding="utf-8") as f:
        cfg = json.load(f)

    app_id = cfg["app_id"]
    name = cfg["name"]
    description = cfg.get("description", "")
    platform = cfg["platform"]  # "android" | "windows"
    executable_name = cfg.get("executable_name", "")
    install_type = cfg.get("install_type", "apk" if platform == "android" else "nsis")
    version = os.environ.get("CSH_VERSION_OVERRIDE", "").strip() or cfg["version"]
    release_notes = os.environ.get("CSH_NOTES_OVERRIDE", "").strip() or cfg.get("release_notes", "Cloud build via GitHub Actions")
    icon_path = cfg.get("icon_path", "icon.png")

    print(f"[CSH Cloud] Authenticating with Google Drive...")
    token = refresh_access_token(oauth)
    store_folder_id = ensure_store_folder(token)
    app_folder_id = ensure_subfolder(token, store_folder_id, app_id)

    # Upload artifact
    artifact_ext = os.path.splitext(artifact_path)[1]
    drive_file_name = f"{app_id}-v{version}{artifact_ext}"
    mime_type = (
        "application/vnd.android.package-archive"
        if artifact_ext.lower() == ".apk"
        else mimetypes.guess_type(artifact_path)[0] or "application/octet-stream"
    )
    size = os.path.getsize(artifact_path)
    digest = sha256_file(artifact_path)
    print(f"[CSH Cloud] Uploading {drive_file_name} ({size:,} bytes, SHA-256: {digest[:12]}...)...")
    existing_art = find_file_in_folder(token, app_folder_id, drive_file_name)
    file_id = upload_file_resumable(token, app_folder_id, artifact_path, drive_file_name, mime_type, existing_art)

    # Upload icon if present
    icon_file_id = None
    if icon_path and os.path.isfile(icon_path):
        print(f"[CSH Cloud] Uploading app icon ({icon_path})...")
        existing_icon = find_file_in_folder(token, app_folder_id, "icon.png")
        icon_file_id = upload_file_resumable(token, app_folder_id, icon_path, "icon.png", "image/png", existing_icon)

    # Read or initialize catalog.json
    catalog_id = find_file_in_folder(token, store_folder_id, CATALOG_NAME)
    if catalog_id:
        catalog = download_json(token, catalog_id)
    else:
        catalog = {"schema_version": 2, "updated_at": "", "apps": []}

    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    new_release = {
        "version": version,
        "release_notes": release_notes,
        "file_id": file_id,
        "file_name": drive_file_name,
        "size": size,
        "sha256": digest,
        "install_type": install_type,
        "published_at": now_iso,
        "published_from": "GitHub Actions (Cloud)",
    }

    apps = catalog.get("apps", [])
    existing_app = next((a for a in apps if a.get("app_id") == app_id), None)
    if existing_app:
        existing_app["name"] = name
        if description:
            existing_app["description"] = description
        existing_app["platform"] = platform
        if executable_name:
            existing_app["executable_name"] = executable_name
        existing_app["latest_version"] = version
        if icon_file_id:
            existing_app["icon_file_id"] = icon_file_id
        rels = [r for r in existing_app.get("releases", []) if r.get("version") != version]
        existing_app["releases"] = [new_release] + rels
    else:
        apps.insert(0, {
            "app_id": app_id,
            "name": name,
            "description": description,
            "platform": platform,
            "executable_name": executable_name,
            "latest_version": version,
            "icon_file_id": icon_file_id,
            "releases": [new_release],
        })

    catalog["schema_version"] = 2
    catalog["updated_at"] = now_iso
    catalog["apps"] = apps

    tmp_cat = "/tmp/csh_catalog.json" if os.name != "nt" else os.path.join(os.environ.get("TEMP", "."), "csh_catalog.json")
    with open(tmp_cat, "w", encoding="utf-8") as f:
        json.dump(catalog, f, indent=2)

    print(f"[CSH Cloud] Updating .CentralAppStore/{CATALOG_NAME}...")
    upload_file_resumable(token, store_folder_id, tmp_cat, CATALOG_NAME, "application/json", catalog_id)
    print(f"[OK] Published {name} v{version} to .CentralAppStore! All devices will now see the Update button.")


if __name__ == "__main__":
    main()
