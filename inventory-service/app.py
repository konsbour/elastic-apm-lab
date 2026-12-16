"""inventory-service: stock lookups and reservations backed by PostgreSQL.

The Elastic APM Python agent instruments Flask (one transaction per request)
and psycopg2 (one span per SQL query). It reads its settings from the
ELASTIC_APM_* environment variables and continues the trace started by
order-service through the incoming traceparent header.
"""

import os
import random
from contextlib import closing

import psycopg2
from elasticapm.contrib.flask import ElasticAPM
from flask import Flask, jsonify

DATABASE_URL = os.environ.get(
    "DATABASE_URL", "postgresql://inventory:inventory@localhost:5432/inventory"
)
SLOW_QUERY_RATE = float(os.environ.get("SLOW_QUERY_RATE", "0.1"))

app = Flask(__name__)
apm = ElasticAPM(app)


def run(sql, params=()):
    """Run one statement in its own connection and return the first row."""
    with closing(psycopg2.connect(DATABASE_URL)) as conn, conn, conn.cursor() as cur:
        cur.execute(sql, params)
        return cur.fetchone() if cur.description else None


@app.get("/health")
def health():
    run("SELECT 1")
    return jsonify(status="UP")


@app.get("/stock/<sku>")
def stock(sku):
    if random.random() < SLOW_QUERY_RATE:
        # Simulated slow query: shows up as a long PostgreSQL span in the trace
        run("SELECT pg_sleep(0.5)")
    row = run("SELECT sku, available FROM stock WHERE sku = %s", (sku,))
    if row is None:
        return jsonify(error="unknown sku", sku=sku), 404
    return jsonify(sku=row[0], available=row[1])


@app.post("/stock/<sku>/reserve")
def reserve(sku):
    row = run(
        "UPDATE stock SET available = available - 1 "
        "WHERE sku = %s AND available > 0 RETURNING available",
        (sku,),
    )
    if row is None:
        return jsonify(sku=sku, status="OUT_OF_STOCK"), 409
    return jsonify(sku=sku, status="RESERVED", available=row[0])
