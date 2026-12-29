"""WallMaster — automatically change home screen and lock screen wallpapers.

The package is stdlib-only. Pillow is used opportunistically (when installed)
to pre-crop/resize images before handing them to the OS; without it the
original image file is applied as-is.
"""

__version__ = "1.0.0"
__all__ = ["__version__"]
