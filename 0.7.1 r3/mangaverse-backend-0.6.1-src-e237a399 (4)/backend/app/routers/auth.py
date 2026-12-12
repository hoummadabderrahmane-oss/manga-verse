import logging
from datetime import timedelta

from fastapi import APIRouter, Depends, HTTPException, Request
from sqlalchemy import select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from ..config import get_settings
from ..db import get_db
from ..deps import current_user
from ..models import RefreshToken, User, new_id, now_utc
from ..redis_client import clear_rate_limit, hit_rate_limit
from ..schemas import AuthOut, LoginIn, RefreshIn, RegisterIn, TokensOut, UserOut
from ..security import (create_access_token, hash_password, hash_refresh_token, needs_rehash,
                        new_refresh_token, verify_password)

router = APIRouter(prefix="/v1/auth", tags=["auth"])
log = logging.getLogger("mangaverse.auth")


def _issue(db: Session, user: User, family_id: str | None = None) -> TokensOut:
    s = get_settings()
    access, ttl = create_access_token(user.id)
    raw, hashed = new_refresh_token()
    db.add(RefreshToken(user_id=user.id, family_id=family_id or new_id(), token_hash=hashed,
                        expires_at=now_utc() + timedelta(days=s.refresh_token_days)))
    return TokensOut(access_token=access, refresh_token=raw, expires_in=ttl)


@router.post("/register", response_model=AuthOut, status_code=201)
def register(body: RegisterIn, db: Session = Depends(get_db)):
    email = body.email.lower()
    user = User(email=email, password_hash=hash_password(body.password))
    db.add(user)
    try:
        db.flush()
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, "An account with this email already exists")
    tokens = _issue(db, user)
    db.commit()
    log.info("user registered", extra={"event": "register", "user_id": user.id})
    return AuthOut(user=UserOut(id=user.id, email=user.email), tokens=tokens)


@router.post("/login", response_model=AuthOut)
def login(body: LoginIn, request: Request, db: Session = Depends(get_db)):
    s = get_settings()
    email = body.email.lower()
    key = f"rl:login:{request.client.host if request.client else '?'}:{email}"
    if hit_rate_limit(key, s.login_rate_limit, s.login_rate_window_seconds):
        log.warning("login rate limited", extra={"event": "login_rate_limited"})
        raise HTTPException(429, "Too many login attempts. Try again later.")
    user = db.scalar(select(User).where(User.email == email))
    if not verify_password(body.password, user.password_hash if user else None) or user is None:
        log.info("login failed", extra={"event": "login_failed"})
        raise HTTPException(401, "Incorrect email or password")
    if needs_rehash(user.password_hash):
        user.password_hash = hash_password(body.password)
    clear_rate_limit(key)
    tokens = _issue(db, user)
    db.commit()
    log.info("login ok", extra={"event": "login", "user_id": user.id})
    return AuthOut(user=UserOut(id=user.id, email=user.email), tokens=tokens)


@router.post("/refresh", response_model=TokensOut)
def refresh(body: RefreshIn, db: Session = Depends(get_db)):
    """Rotation: each refresh token works once. Presenting a used token revokes the whole family."""
    row = db.scalar(select(RefreshToken).where(RefreshToken.token_hash == hash_refresh_token(body.refresh_token)).with_for_update())
    if row is None:
        raise HTTPException(401, "Invalid refresh token")
    if row.used or row.revoked:
        db.execute(update(RefreshToken).where(RefreshToken.family_id == row.family_id).values(revoked=True))
        db.commit()
        log.warning("refresh token reuse, family revoked", extra={"event": "refresh_reuse", "user_id": row.user_id})
        raise HTTPException(401, "Refresh token already used")
    if row.expires_at < now_utc():
        raise HTTPException(401, "Refresh token expired")
    user = db.get(User, row.user_id)
    if user is None:
        raise HTTPException(401, "Invalid refresh token")
    row.used = True
    tokens = _issue(db, user, family_id=row.family_id)
    db.commit()
    return tokens


@router.post("/logout", status_code=204)
def logout(body: RefreshIn, db: Session = Depends(get_db)):
    row = db.scalar(select(RefreshToken).where(RefreshToken.token_hash == hash_refresh_token(body.refresh_token)))
    if row is not None:
        db.execute(update(RefreshToken).where(RefreshToken.family_id == row.family_id).values(revoked=True))
        db.commit()


@router.get("/me", response_model=UserOut)
def me(user: User = Depends(current_user)):
    return UserOut(id=user.id, email=user.email)
