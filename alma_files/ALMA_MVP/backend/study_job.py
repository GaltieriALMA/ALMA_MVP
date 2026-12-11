
import sqlite3

from backend.study_cycle import run_once
from backend.study_free_gemini import run_review

def run(authorized=False):

    if authorized is not True:
        return {"status": "disabled"}

    study = run_once(True)

    evaluation = {"status": "not_available"}

    if (
        study.get("review") == "pending_verification"
        or study.get("status") == "daily_limit"
    ):
        try:
            evaluation = run_review(True)
        except sqlite3.Error:
            evaluation = {"status": "storage_error"}

    return {
        "status": "completed",
        "study": study,
        "evaluation": evaluation,
        "learned": False
    }
