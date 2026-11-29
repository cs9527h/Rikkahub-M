FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /srv

COPY requirements.txt ./
# 国内机器直连 PyPI 常会读超时；镜像地址从构建参数传入，默认仍走官方源
ARG PIP_INDEX_URL=https://pypi.org/simple
RUN pip install --no-cache-dir --index-url "$PIP_INDEX_URL" --timeout 60 --retries 5 -r requirements.txt

COPY app ./app

# 非 root、无 shell 的家目录，容器被打穿也拿不到宿主机
RUN useradd --system --uid 10001 --home /srv telemetry \
    && mkdir -p /data && chown -R telemetry:telemetry /data /srv
USER telemetry

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --retries=3 \
  CMD python -c "import urllib.request;urllib.request.urlopen('http://127.0.0.1:8080/v1/health',timeout=2)"

# 关掉访问日志：默认访问日志会写 IP 和 UA，与"不持久化 IP"直接冲突
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8080", \
     "--no-access-log", "--proxy-headers", "--forwarded-allow-ips", "127.0.0.1"]
