"""Python client for the API platform gateway."""

from __future__ import annotations

import hashlib
import hmac
import time
import uuid
from urllib.parse import urlsplit
from typing import Any, Mapping, Optional

import requests


class ApiPlatformError(RuntimeError):
    """Raised when the gateway returns an error or the request cannot complete."""

    def __init__(self, message: str, status_code: Optional[int] = None, response: Any = None):
        super().__init__(message)
        self.status_code = status_code
        self.response = response


class ApiClient:
    def __init__(
        self,
        access_key: str,
        secret_key: str,
        base_url: str,
        timeout: float = 30,
        session: Optional[requests.Session] = None,
    ):
        if not access_key or not secret_key or not base_url:
            raise ValueError("access_key、secret_key 和 base_url 不能为空")
        if timeout <= 0:
            raise ValueError("timeout 必须大于 0")
        parsed_base = urlsplit(base_url)
        if parsed_base.scheme not in {"http", "https"} or not parsed_base.netloc or parsed_base.username or parsed_base.password:
            raise ValueError("base_url 必须是无用户信息的 HTTP(S) 地址")
        self.access_key = access_key
        self.secret_key = secret_key
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout
        self.session = session or requests.Session()

    def _headers(self) -> dict[str, str]:
        timestamp = str(int(time.time() * 1000))
        nonce = uuid.uuid4().hex[:16]
        # 必须与网关 SignUtil 的 TreeMap 排序规则保持一致。
        canonical = (
            f"accessKey={self.access_key}"
            f"&nonce={nonce}"
            f"&timestamp={timestamp}"
        )
        sign = hmac.new(
            self.secret_key.encode("utf-8"),
            canonical.encode("utf-8"),
            hashlib.sha256,
        ).hexdigest()
        return {
            "accessKey": self.access_key,
            "timestamp": timestamp,
            "nonce": nonce,
            "sign": sign,
        }

    def request(
        self,
        method: str,
        path: str,
        *,
        params: Optional[Mapping[str, Any]] = None,
        json: Any = None,
        headers: Optional[Mapping[str, str]] = None,
    ) -> Any:
        url = f"{self.base_url}/{path.lstrip('/')}"
        request_headers = self._headers()
        if headers:
            request_headers.update(headers)
        try:
            response = self.session.request(
                method=method.upper(),
                url=url,
                params=params,
                json=json,
                headers=request_headers,
                timeout=self.timeout,
            )
        except requests.RequestException as exc:
            raise ApiPlatformError(f"API 请求失败：{exc}") from exc

        try:
            data = response.json()
        except ValueError:
            data = response.text
        if not response.ok:
            message = data.get("msg") or data.get("message") if isinstance(data, dict) else data
            raise ApiPlatformError(
                f"API 请求失败：{response.status_code}：{message or '未知错误'}",
                response.status_code,
                data,
            )
        return data

    def get(self, path: str, params: Optional[Mapping[str, Any]] = None) -> Any:
        return self.request("GET", path, params=params)

    def post(self, path: str, json: Any = None) -> Any:
        return self.request("POST", path, json=json)

    def put(self, path: str, json: Any = None) -> Any:
        return self.request("PUT", path, json=json)

    def delete(self, path: str, params: Optional[Mapping[str, Any]] = None) -> Any:
        return self.request("DELETE", path, params=params)
