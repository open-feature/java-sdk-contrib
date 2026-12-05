Self-signed certificate and key for tests only; never use outside this module's tests.

Regenerate with:

```bash
openssl req -x509 -newkey rsa:2048 -nodes -keyout server-key.pem -out server-cert.pem -days 36500 \
  -subj "/CN=flagd-testcontainer" -addext "subjectAltName=DNS:localhost,DNS:flagd,IP:127.0.0.1"
```
