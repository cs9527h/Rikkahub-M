FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /srv

COPY requirements.txt ./
ARG PIP_INDEX_URL=https://pypi.org/simple
RUN pip install --no-cache-dir --index-url "$PIP_INDEX_URL" --timeout 60 --retries 5 -r requirements.txt

COPY app ./app

RUN useradd --system --uid 10002 --home /srv feedback \
    && mkdir -p /data/images && chown -R feedback:feedback /data /srv
USER feedback

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --retries=3 \
  CMD python -c "import urllib.request;urllib.request.urlopen('http://127.0.0.1:8080/v1/health',timeout=2)"

# --no-access-log：默认访问日志会写 IP 与 UA，与本服务的隐私承诺冲突
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8080", \
     "--no-access-log", "--proxy-headers", "--forwarded-allow-ips", "127.0.0.1"]
