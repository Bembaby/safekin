FROM astral/uv:0.14.0@sha256:63f073253f2826c7776cfd6072c08003422c4ada0ed87c7edc734ad2358f2c7f AS uv
FROM python:3.13.18-slim-bookworm@sha256:e7eb637a371cde6969075753238611dfda78dc9eeea4b5790708ebf4f1addee7 AS base
COPY --from=uv /uv /usr/local/bin/uv
ENV UV_PYTHON_DOWNLOADS=never UV_NO_CACHE=1 PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /lab/reporting
COPY reporting/uv.lock reporting/pyproject.toml ./
RUN uv sync --locked --no-install-project --no-dev
COPY reporting/src ./src
RUN uv sync --locked --no-dev --no-editable
ENV PATH="/lab/reporting/.venv/bin:$PATH"

FROM base AS tests
RUN uv sync --locked --no-editable
COPY contracts/fixtures/visit.json /lab/contracts/fixtures/visit.json
COPY contracts/reporting.openapi.json /lab/contracts/
COPY reporting/tests ./tests
USER 10001:10001
CMD ["pytest", "-q", "-p", "no:cacheprovider", "tests/integration"]

FROM base AS service
USER 10001:10001
ENTRYPOINT ["python", "-m", "safekin_reporting"]
CMD ["serve"]
