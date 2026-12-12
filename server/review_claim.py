"""Run with reviewer DB credentials after checking independent trip evidence."""
import argparse
from uuid import UUID
from api import connect

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("ticket", type=UUID)
    parser.add_argument("evidence_ref", help="Unique study record for this observed journey")
    args = parser.parse_args()
    if not args.evidence_ref.strip():
        parser.error("Supply an independent evidence reference")
    with connect() as conn, conn.cursor() as c:
        c.execute("""INSERT INTO carbon_verified(ticket_id, member_id, grams, evidence_ref)
                     SELECT ticket_id, member_id, scenario_grams, %s FROM carbon_claims
                     WHERE ticket_id=%s AND scenario_grams>0 RETURNING grams""",
                  (args.evidence_ref.strip(), args.ticket))
        row = c.fetchone()
        if row is None:
            parser.error("No eligible claim")
        print(f"Approved comparison: {row[0]} g CO2e")

if __name__ == "__main__":
    main()
