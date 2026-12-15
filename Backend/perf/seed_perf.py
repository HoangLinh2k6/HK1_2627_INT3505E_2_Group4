import json
import os
import random
from datetime import datetime, timedelta
from pathlib import Path

import pymysql

DB_HOST = os.getenv("PERF_DB_HOST", "127.0.0.1")
DB_PORT = int(os.getenv("PERF_DB_PORT", "3307"))
DB_USER = os.getenv("PERF_DB_USER", "perf")
DB_PASSWORD = os.getenv("PERF_DB_PASSWORD", "perf123")
DB_NAME = os.getenv("PERF_DB_NAME", "datsan_perf")

TARGET_VENUES = 300
TARGET_COURTS = 900
TARGET_BOOKINGS = 3000

HANOI_DISTRICTS = [
    "Cau Giay",
    "Dong Da",
    "Thanh Xuan",
    "Ha Dong",
    "Ba Dinh",
    "Hai Ba Trung",
    "Hoang Mai",
    "Long Bien",
    "Nam Tu Liem",
    "Tay Ho",
]

OTHER_CITIES = [
    ("Ho Chi Minh", ["District 1", "District 3", "District 7", "Thu Duc", "Binh Thanh"]),
    ("Da Nang", ["Hai Chau", "Son Tra", "Thanh Khe"]),
]

AMENITIES_POOL = [
    "parking,lights,water,changing",
    "parking,lights,water",
    "parking,lights,changing,wifi",
    "lights,water,changing",
]


def load_catalog_seed(conn):
    seed_path = Path(__file__).resolve().parent.parent / "seed" / "seed_catalog.sql"
    sql_text = seed_path.read_text(encoding="utf-8")
    sql_text = sql_text.replace("USE defaultdb;", f"USE {DB_NAME};")

    # Strip single-line comments and split by semicolon
    lines = []
    for line in sql_text.splitlines():
        stripped = line.strip()
        if stripped.startswith("--") or not stripped:
            continue
        lines.append(line)
    cleaned = "\n".join(lines)
    statements = [stmt.strip() for stmt in cleaned.split(";") if stmt.strip()]

    with conn.cursor() as cur:
        for stmt in statements:
            cur.execute(stmt)
    conn.commit()
    print(f"[seed_perf] Loaded base catalog from {seed_path.name}")


def seed_perf_data(conn):
    rng = random.Random(42)

    with conn.cursor() as cur:
        cur.execute("SELECT id FROM users WHERE role = 'OWNER' ORDER BY id LIMIT 1")
        owner_id = cur.fetchone()[0]

        cur.execute("SELECT id FROM users WHERE role = 'CUSTOMER' ORDER BY id")
        customer_ids = [row[0] for row in cur.fetchall()]

        cur.execute("SELECT id, name FROM sport_types ORDER BY id")
        sport_types = cur.fetchall()
        sport_ids = [row[0] for row in sport_types]

        cur.execute("SELECT COUNT(*) FROM venues")
        existing_venues = cur.fetchone()[0]

        # 1. Seed venues up to TARGET_VENUES
        venues_to_add = max(0, TARGET_VENUES - existing_venues)
        if venues_to_add > 0:
            venue_rows = []
            for i in range(1, venues_to_add + 1):
                if i <= int(venues_to_add * 0.72):
                    city = "Hanoi"
                    district = HANOI_DISTRICTS[(i - 1) % len(HANOI_DISTRICTS)]
                else:
                    city, districts = OTHER_CITIES[i % len(OTHER_CITIES)]
                    district = districts[i % len(districts)]
                venue_rows.append((
                    owner_id,
                    f"Perf Sports Complex {i:03d}",
                    f"{10 + (i % 190)} Perf Street, {district}",
                    district,
                    city,
                    f"Synthetic load-test venue #{i:03d} in {district}, {city}.",
                    "06:00:00",
                    "22:00:00",
                    "ACTIVE",
                    AMENITIES_POOL[i % len(AMENITIES_POOL)],
                    f"pitch-{(i % 3) + 1}",
                ))
            cur.executemany(
                """
                INSERT INTO venues (
                    owner_id, name, address, district, city, description,
                    open_time, close_time, status, amenities, image_key
                ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                """,
                venue_rows,
            )
            conn.commit()
            print(f"[seed_perf] Inserted {venues_to_add} venues")

        cur.execute("SELECT id FROM venues WHERE status = 'ACTIVE' ORDER BY id")
        venue_ids = [row[0] for row in cur.fetchall()]

        # 2. Seed courts up to TARGET_COURTS
        cur.execute("SELECT COUNT(*) FROM courts")
        existing_courts = cur.fetchone()[0]
        courts_to_add = max(0, TARGET_COURTS - existing_courts)
        if courts_to_add > 0:
            court_rows = []
            for idx in range(courts_to_add):
                venue_id = venue_ids[idx % len(venue_ids)]
                court_num = (idx // len(venue_ids)) + 1
                sport_id = sport_ids[idx % len(sport_ids)]
                price = rng.choice([120000, 150000, 180000, 200000, 250000, 300000])
                team_size = 5 if (idx % 4 == 1) else None
                court_rows.append((
                    venue_id,
                    sport_id,
                    f"Court P-{court_num}-{idx + 1}",
                    price,
                    "AVAILABLE",
                    team_size,
                    f"Load test court #{idx + 1}",
                    f"pitch-{(idx % 3) + 1}",
                ))
            cur.executemany(
                """
                INSERT INTO courts (
                    venue_id, sport_type_id, name, base_price_per_hour,
                    status, team_size, description, image_key
                ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s)
                """,
                court_rows,
            )
            conn.commit()
            print(f"[seed_perf] Inserted {courts_to_add} courts")

        cur.execute("SELECT id, base_price_per_hour FROM courts WHERE status = 'AVAILABLE' ORDER BY id")
        courts = cur.fetchall()
        court_ids = [row[0] for row in courts]
        court_price = {row[0]: float(row[1] or 150000) for row in courts}

        # 3. Seed bookings up to TARGET_BOOKINGS across next 30 days
        cur.execute("SELECT COUNT(*) FROM bookings")
        existing_bookings = cur.fetchone()[0]
        bookings_to_add = max(0, TARGET_BOOKINGS - existing_bookings)
        if bookings_to_add > 0:
            base_date = datetime.now().replace(hour=0, minute=0, second=0, microsecond=0) + timedelta(days=1)
            booking_rows = []
            statuses = ["CONFIRMED", "CONFIRMED", "CONFIRMED", "PENDING", "CANCELLED"]
            for i in range(bookings_to_add):
                court_id = court_ids[i % len(court_ids)]
                user_id = customer_ids[i % len(customer_ids)]
                day_offset = rng.randint(0, 29)
                hour = rng.choice([7, 8, 9, 10, 14, 15, 16, 17, 18, 19, 20])
                start_dt = base_date + timedelta(days=day_offset, hours=hour)
                end_dt = start_dt + timedelta(hours=1)
                status = statuses[i % len(statuses)]
                expires_at = (start_dt - timedelta(minutes=15)) if status == "PENDING" else None
                total = court_price[court_id] + (100000 if 17 <= hour < 22 else 0)
                booking_rows.append((
                    user_id,
                    court_id,
                    start_dt.strftime("%Y-%m-%d %H:%M:%S"),
                    end_dt.strftime("%Y-%m-%d %H:%M:%S"),
                    total,
                    status,
                    expires_at.strftime("%Y-%m-%d %H:%M:%S") if expires_at else None,
                    f"Perf booking #{i + 1}",
                ))
            cur.executemany(
                """
                INSERT INTO bookings (
                    user_id, court_id, start_time, end_time,
                    total_price, status, expires_at, note
                ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s)
                """,
                booking_rows,
            )
            conn.commit()
            print(f"[seed_perf] Inserted {bookings_to_add} bookings")

        # Export IDs for locustfile
        cur.execute("SELECT COUNT(*) FROM venues")
        total_venues = cur.fetchone()[0]
        cur.execute("SELECT COUNT(*) FROM courts")
        total_courts = cur.fetchone()[0]
        cur.execute("SELECT COUNT(*) FROM bookings")
        total_bookings = cur.fetchone()[0]
        cur.execute("SELECT COUNT(*) FROM reviews")
        total_reviews = cur.fetchone()[0]

    ids_path = Path(__file__).resolve().parent / "perf_ids.json"
    ids_path.write_text(
        json.dumps(
            {
                "venueIds": venue_ids,
                "courtIds": court_ids,
                "counts": {
                    "venues": total_venues,
                    "courts": total_courts,
                    "bookings": total_bookings,
                    "reviews": total_reviews,
                },
            },
            indent=2,
        ),
        encoding="utf-8",
    )
    print(
        f"[seed_perf] Done. Totals -> venues={total_venues}, courts={total_courts}, "
        f"bookings={total_bookings}, reviews={total_reviews}"
    )


def main():
    conn = pymysql.connect(
        host=DB_HOST,
        port=DB_PORT,
        user=DB_USER,
        password=DB_PASSWORD,
        database=DB_NAME,
        charset="utf8mb4",
        autocommit=False,
    )
    try:
        load_catalog_seed(conn)
        seed_perf_data(conn)
    finally:
        conn.close()


if __name__ == "__main__":
    main()
