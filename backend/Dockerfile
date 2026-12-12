FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    ROADGUARD_HOST=0.0.0.0 \
    ROADGUARD_PORT=8000 \
    ROADGUARD_DB_PATH=/var/lib/roadguard/roadguard_phase1.db

WORKDIR /app

RUN addgroup --system roadguard && adduser --system --ingroup roadguard roadguard \
    && mkdir -p /var/lib/roadguard \
    && chown -R roadguard:roadguard /var/lib/roadguard /app

COPY roadguard_api/ /app/roadguard_api/
COPY data/ /app/data/
COPY sql/ /app/sql/

USER roadguard

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD python -c "import os, urllib.request; port = os.environ.get('ROADGUARD_PORT', '8000'); urllib.request.urlopen(f'http://127.0.0.1:{port}/health', timeout=3)" || exit 1

CMD ["python", "-m", "roadguard_api.server"]
