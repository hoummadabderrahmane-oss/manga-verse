"""Catalogue API: the only way the Android app reaches a provider.

Android never calls MangaDex, MangaUpdates or anyone else directly. It calls these endpoints, which
carry the compliance gate, the rate limits, the shared cache and the attribution.
"""
from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, Query

from ..config import get_settings
from ..deps import current_user
from ..models import User
from ..providers.registry import build_registry
from .filters import SORTS
from .normalization import CANONICAL_GENRES, KINDS, STATUSES
from .schemas import CatalogDetailResponse, CatalogSearchResponse
from .service import CatalogCache, CatalogService

router = APIRouter(prefix="/v1/catalog", tags=["catalog"])

_service: CatalogService | None = None


def get_service() -> CatalogService:
    global _service
    if _service is None:
        settings = get_settings()
        _service = CatalogService(
            registry=build_registry(),
            cache=CatalogCache(ttl=settings.catalog_cache_ttl_seconds),
            timeout=settings.catalog_provider_timeout_seconds,
            page_size=settings.catalog_page_size,
        )
    return _service


def set_service_for_tests(service: CatalogService | None) -> None:
    global _service
    _service = service


@router.get("/providers")
def list_providers(_: User = Depends(current_user)) -> dict:
    """Which sources are live, and the audited reason for each one that is off."""
    service = get_service()
    statuses = [p.status() for p in service.registry.all()]
    reviewed = next((s.get("reviewed_on") for s in statuses if s.get("reviewed_on")), None)
    return {"reviewed_on": reviewed, "providers": statuses}


@router.get("/filters")
def list_filters(_: User = Depends(current_user)) -> dict:
    """The filter vocabulary the app draws its chips from, so both sides use the same words."""
    return {"kinds": ["All", *KINDS], "statuses": list(STATUSES), "sorts": list(SORTS),
            "genres": list(CANONICAL_GENRES)}


@router.get("/search", response_model=CatalogSearchResponse)
def search(q: str = Query(default="", max_length=100),
           kind: str | None = Query(default=None),
           genre: list[str] | None = Query(default=None),
           status: str | None = Query(default=None),
           min_rating: float | None = Query(default=None, ge=0, le=10),
           sort: str = Query(default="relevance"),
           limit: int = Query(default=20, ge=1, le=50),
           offset: int = Query(default=0, ge=0, le=500),
           service: CatalogService = Depends(get_service),
           _: User = Depends(current_user)) -> CatalogSearchResponse:
    if sort not in SORTS:
        raise HTTPException(422, f"sort must be one of {', '.join(SORTS)}")
    if kind and kind.casefold() != "all" and kind.capitalize() not in KINDS:
        raise HTTPException(422, f"kind must be one of All, {', '.join(KINDS)}")
    if status and status.capitalize() not in STATUSES:
        raise HTTPException(422, f"status must be one of {', '.join(STATUSES)}")
    return service.search(q, kind=kind, genres=list(genre or []), status=status, min_rating=min_rating,
                          sort=sort, limit=limit, offset=offset)


@router.get("/titles/{provider_id}/{item_id}", response_model=CatalogDetailResponse)
def title(provider_id: str, item_id: str, service: CatalogService = Depends(get_service),
          _: User = Depends(current_user)) -> CatalogDetailResponse:
    detail = service.title(provider_id, item_id)
    if detail is None:
        raise HTTPException(404, "Title not found on that source")
    return detail
