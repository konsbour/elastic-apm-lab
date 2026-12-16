// payment-service: simulated card payments.
//
// The Elastic APM Node.js agent must start before any other module is loaded,
// so it can instrument Express. It reads its settings from ELASTIC_APM_* env vars
// and joins the trace started by order-service through the traceparent header.
const apm = require('elastic-apm-node').start();

const crypto = require('node:crypto');
const express = require('express');

const PORT = Number(process.env.PORT || 3000);
const FAILURE_RATE = Number(process.env.PAYMENT_FAILURE_RATE || 0.1);

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const app = express();
app.use(express.json());

app.get('/health', (req, res) => res.json({ status: 'UP' }));

app.post('/payments', async (req, res) => {
  // Custom span: visible as its own bar inside the payment-service part of the trace
  const span = apm.startSpan('fraud check', 'app', 'internal');
  await sleep(20 + Math.random() * 80);
  if (span) span.end();

  await sleep(50 + Math.random() * 200); // talking to the "card processor"

  if (Math.random() < FAILURE_RATE) {
    apm.captureError(new Error('Card processor timeout (simulated)'));
    return res.status(502).json({ status: 'DECLINED', reason: 'processor timeout' });
  }
  return res.status(201).json({
    paymentId: crypto.randomUUID(),
    status: 'APPROVED',
    amount: req.body && req.body.amount,
  });
});

app.listen(PORT, () => console.log(`payment-service listening on ${PORT}`));
