"""Strict public metadata parsing and current trusted workflow identity."""
import json
import os
import re


class VerificationError(Exception):
    pass


def require(condition, message):
    if not condition:
        raise VerificationError(message)


def strict_json(data):
    # Duplicate keys can be interpreted differently by Gradle, a provider or a receipt verifier.
    def unique(pairs):
        result = {}
        for key, value in pairs:
            require(key not in result, "duplicate JSON key")
            result[key] = value
        return result

    def nonfinite(_):
        raise VerificationError("non-finite number in JSON")

    if isinstance(data, bytes):
        data = data.decode("utf-8-sig", errors="strict")
    return json.loads(data, object_pairs_hook=unique, parse_constant=nonfinite)


def validate_workflow(value):
    require(isinstance(value, dict) and set(value) == {"source_sha", "run_id", "run_attempt"},
            "invalid workflow receipt fields")
    require(all(isinstance(v, str) for v in value.values()) and
            re.fullmatch(r"[0-9a-f]{40}", value["source_sha"]) and
            re.fullmatch(r"[1-9][0-9]{0,19}", value["run_id"]) and
            re.fullmatch(r"[1-9][0-9]{0,19}", value["run_attempt"]), "invalid workflow receipt identity")
    return dict(value)


def current_workflow():
    require(os.environ.get("GITHUB_REPOSITORY") == "pyrlyn/tessera" and
            os.environ.get("GITHUB_EVENT_NAME") == "workflow_dispatch" and
            os.environ.get("GITHUB_REF") == "refs/heads/main", "not the trusted manual main workflow")
    return validate_workflow({"source_sha": os.environ.get("GITHUB_SHA"),
                              "run_id": os.environ.get("GITHUB_RUN_ID"),
                              "run_attempt": os.environ.get("GITHUB_RUN_ATTEMPT")})
