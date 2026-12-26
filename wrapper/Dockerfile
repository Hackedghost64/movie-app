FROM python:3.12-slim

WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY . .

ENV PORT=8399
EXPOSE 8399

CMD ["sh", "-c", "uvicorn moviebox_wrapper.main:app --host 0.0.0.0 --port ${PORT:-8399}"]
