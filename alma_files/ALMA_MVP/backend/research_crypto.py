"""Proteccion autenticada de informes."""

import os
import json
import base64
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

PREFIX = "ALMAR1:"

def report_key():
    value = os.getenv("ALMA_RESEARCH_KEY", "")
    key = base64.b64decode(value, altchars=b"-_", validate=True)
    if len(key) != 32:
        raise ValueError("Clave de investigacion no disponible")
    return key

def context(run_id, owner_id):
    return json.dumps(
        [run_id, owner_id],
        separators=(",", ":")
    ).encode("utf-8")

def seal_report(payload, run_id, owner_id):
    nonce = os.urandom(12)
    encrypted = AESGCM(report_key()).encrypt(
        nonce, payload.encode("utf-8"),
        context(run_id, owner_id)
    )
    return PREFIX + base64.urlsafe_b64encode(
        nonce + encrypted
    ).decode("ascii")

def open_report(payload, run_id, owner_id):
    if not payload.startswith(PREFIX):
        raise ValueError("Informe sin proteccion")

    data = base64.urlsafe_b64decode(
        payload[len(PREFIX):]
    )

    return AESGCM(report_key()).decrypt(
        data[:12], data[12:],
        context(run_id, owner_id)
    ).decode("utf-8")
