import json
import random
from datetime import date, timedelta
from pathlib import Path
from urllib.parse import quote

from locust import HttpUser, between, task

IDS_PATH = Path(__file__).resolve().parent / "perf_ids.json"


def _load_ids():
    if IDS_PATH.exists():
        data = json.loads(IDS_PATH.read_text(encoding="utf-8"))
        venue_ids = data.get("venueIds") or [1, 2, 3]
        court_ids = data.get("courtIds") or [1, 2, 3]
        return venue_ids, court_ids
    return [1, 2, 3], [1, 2, 3]


VENUE_IDS, COURT_IDS = _load_ids()
FUTURE_DATES = [(date.today() + timedelta(days=d)).isoformat() for d in range(1, 31)]


class DatsanUser(HttpUser):
    wait_time = between(0.2, 0.8)

    @task(4)
    def list_venues_hanoi(self):
        self.client.get(
            "/api/v1/venues?city=Hanoi&page=1&size=12",
            name="GET /venues",
        )

    @task(3)
    def get_venue_detail(self):
        venue_id = random.choice(VENUE_IDS)
        self.client.get(
            f"/api/v1/venues/{venue_id}",
            name="GET /venues/{id}",
        )

    @task(3)
    def get_court_availability(self):
        court_id = random.choice(COURT_IDS)
        target_date = random.choice(FUTURE_DATES)
        self.client.get(
            f"/api/v1/courts/{court_id}/availability?date={target_date}",
            name="GET /courts/{id}/availability",
        )

    @task(2)
    def get_court_quote(self):
        court_id = random.choice(COURT_IDS)
        target_date = random.choice(FUTURE_DATES)
        start = quote(f"{target_date}T18:00:00+07:00", safe="")
        end = quote(f"{target_date}T19:00:00+07:00", safe="")
        self.client.get(
            f"/api/v1/courts/{court_id}/quote?start={start}&end={end}",
            name="GET /courts/{id}/quote",
        )

    @task(1)
    def get_venue_review_summary(self):
        venue_id = random.choice(VENUE_IDS)
        self.client.get(
            f"/api/v1/venues/{venue_id}/reviews/summary",
            name="GET /venues/{id}/reviews/summary",
        )
