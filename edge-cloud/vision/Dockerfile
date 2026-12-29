ARG VISION_BACKEND=opencv
FROM python:3.11-slim AS base
WORKDIR /app
COPY --from=ghcr.io/astral-sh/uv:0.11.32 /uv /usr/local/bin/uv
ENV PATH="/app/.venv/bin:$PATH" PYTHONDONTWRITEBYTECODE=1
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev
EXPOSE 8000
CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8000", "--no-access-log"]

FROM base AS opencv
ENV VISION_BACKEND=opencv

FROM base AS yolo
ENV VISION_BACKEND=yolo
RUN uv sync --frozen --no-dev --extra yolo --extra depth --no-install-package opencv-python
COPY weights/yolov8l-worldv2.pt weights/vocabulary.pt ./weights/
COPY weights/depth/ ./weights/depth/

FROM ${VISION_BACKEND}
COPY *.py ./
