FROM python:3.12-alpine

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    CALENDARS_HOST=0.0.0.0 \
    CALENDARS_PORT=8787 \
    CALENDARS_DATA_DIR=/data

WORKDIR /app

COPY app.py /app/app.py
COPY static /app/static

RUN addgroup -S calendars && adduser -S calendars -G calendars \
    && mkdir -p /data \
    && chown -R calendars:calendars /app /data

USER calendars

EXPOSE 8787

HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
    CMD wget -qO- http://127.0.0.1:8787/api/health || exit 1

CMD ["python3", "/app/app.py"]
