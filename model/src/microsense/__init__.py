"""MicroSense model framework.

This package contains the motion/habit models and reproducible data,
training, evaluation and inference utilities. It intentionally does not
contain UI code, participant data or unverified performance claims.
"""

from .config import HabitConfig, MotionConfig, SignalSpec

__all__ = ["SignalSpec", "MotionConfig", "HabitConfig"]
__version__ = "0.1.0"

