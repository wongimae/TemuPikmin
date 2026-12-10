import hashlib
import secrets
from uuid import uuid4

from api import connect


def main():
    user_id = uuid4()
    code = secrets.token_hex(32)
    with connect() as conn:
        conn.execute(
            "INSERT INTO participants (user_id, code_hash) VALUES (%s, %s)",
            (user_id, hashlib.sha256(code.encode()).digest()),
        )
    print(f"User ID: {user_id}")
    print(f"Participant code: {code}")


if __name__ == "__main__":
    main()
