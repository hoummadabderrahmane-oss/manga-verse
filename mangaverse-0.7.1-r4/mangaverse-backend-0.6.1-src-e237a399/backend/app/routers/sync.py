import logging
import time

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from ..config import get_settings
from ..db import get_db
from ..deps import current_user
from ..models import DownloadRecord, LibraryEntry, ReadingProgress, User
from ..schemas import DownloadOut, LibraryOut, ProgressOut, SyncIn, SyncOut
from ..sync_service import MergeResult, merge_download, merge_library, merge_progress, pull

router = APIRouter(prefix="/v1", tags=["sync"])
log = logging.getLogger("mangaverse.sync")


@router.post("/sync", response_model=SyncOut)
def sync(body: SyncIn, db: Session = Depends(get_db), user: User = Depends(current_user)):
    """Push this device's changes, then pull everything after body.cursor, in one transaction."""
    s = get_settings()
    now_ms = int(time.time() * 1000)
    res = MergeResult()
    for it in body.library:
        merge_library(db, user.id, body.device_id, it, now_ms, s.max_future_skew_ms, res)
    for it in body.progress:
        merge_progress(db, user.id, body.device_id, it, now_ms, s.max_future_skew_ms, res)
    for it in body.downloads:
        merge_download(db, user.id, body.device_id, it, now_ms, s.max_future_skew_ms, res)
    db.flush()

    n = s.sync_page_size
    lib = pull(db, LibraryEntry, user.id, body.cursor, n)
    prog = pull(db, ReadingProgress, user.id, body.cursor, n)
    dls = pull(db, DownloadRecord, user.id, body.cursor, n)
    full = [lst for lst in (lib, prog, dls) if len(lst) == n]
    has_more = bool(full)
    if has_more:
        cursor = min(lst[-1].server_seq for lst in full)
        lib, prog, dls = ([r for r in lst if r.server_seq <= cursor] for lst in (lib, prog, dls))
    else:
        cursor = max([body.cursor] + [r.server_seq for lst in (lib, prog, dls) for r in lst])
    db.commit()
    log.info("sync", extra={"event": "sync", "user_id": user.id, "pushed": len(body.library) + len(body.progress) + len(body.downloads),
                            "pulled": len(lib) + len(prog) + len(dls), "conflicts": len(res.conflicts), "rejected": len(res.rejected)})
    return SyncOut(cursor=cursor, has_more=has_more,
                   library=[LibraryOut.model_validate(r) for r in lib],
                   progress=[ProgressOut.model_validate(r) for r in prog],
                   downloads=[DownloadOut.model_validate(r) for r in dls],
                   conflicts=res.conflicts, rejected=res.rejected)
