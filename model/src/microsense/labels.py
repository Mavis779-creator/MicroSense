"""Label normalisation shared by public-data adapters and inference."""

from __future__ import annotations

import re


NEUTRAL_HABIT_LABELS = frozenset({"staying_still", "sitting", "standing"})

# These labels are useful for weighting difficult negatives and for reporting.
# They are hints, not claims that every dataset contains every class.
CONFUSER_HABIT_LABELS = frozenset(
    {
        "face_touch",
        "eating",
        "smoking",
        "drinking",
        "chin_resting",
        "adjusting_glasses",
        "wiping_mouth",
        "arranging_hair",
        "hand_at_mouth",
        "hand_tapping",
        "knuckle_cracking",
        "knuckles_cracking",
        "hand_scratching",
        "ear_rubbing",
        "forehead_rubbing",
        "nape_rubbing",
        "hair_pulling",
    }
)


def normalize_label(value: object) -> str:
    """Return a stable lower-case snake_case label."""

    text = str(value).strip().lower()
    text = re.sub(r"[\s\-/]+", "_", text)
    text = re.sub(r"_+", "_", text)
    return text.strip("_")


def human_label(label: str) -> str:
    """Return a readable title without changing the canonical label."""

    return label.replace("_", " ").title()

