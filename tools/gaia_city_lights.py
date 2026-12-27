# SPDX-License-Identifier: GPL-3.0-or-later
"""Fit the dim ETC1 blocks of Gaia's distant city lights to the two dusk gates."""
import struct

import numpy as np


_STEPS = np.array([[2, 8], [5, 17], [9, 29], [13, 42], [18, 60], [24, 80],
                   [33, 106], [47, 183]], np.int16)
_MODIFIERS = np.concatenate((_STEPS, -_STEPS), axis=1)
# Any two of these 5-bit bases fit ETC1's signed 3-bit differential. G and B are
# identical. The unmodified SDK block stays in contention for brighter cities.
_BASES = np.array([(r, g) for r in range(4) for g in range(r + 1)], np.int16)
_PALETTES = np.clip(8 * _BASES[:, None, None, :] + _MODIFIERS[None, :, :, None],
                    0, 255).reshape(-1, 4, 2).astype(np.float32)


def _decode(blocks):
    """Return street and core samples in row order for each encoded 4×4 block."""
    header = blocks[:, 3]
    differential = (header[:, None] & 2) != 0
    pair = blocks[:, :2].astype(np.int16)
    first = pair >> 3
    second = first + ((pair & 7) ^ 4) - 4
    first = np.where(differential, (first << 3) + (first >> 2), 17 * (pair >> 4))
    second = np.where(differential, (second << 3) + (second >> 2), 17 * (pair & 15))
    samples = np.empty((len(blocks), 4, 4, 2), np.uint8)
    for k in range(16):
        x, y = divmod(k, 4)  # ETC1 stores selector bits in column order.
        upper = np.where(header & 1, y >= 2, x >= 2)
        base = np.where(upper[:, None], second, first)
        table = np.where(upper, (header >> 2) & 7, header >> 5)
        byte, bit = divmod(k, 8)
        selector = ((blocks[:, 7 - byte] >> bit) & 1) | (((blocks[:, 5 - byte] >> bit) & 1) << 1)
        samples[:, y, x] = np.clip(base + _MODIFIERS[table, selector, None], 0, 255)
    return samples


def _error(delta):
    # Ratio of street to core luma in gaiaFragment.frag at night and twilight,
    # with a small independent street term to keep the amber network visible.
    street, core = delta[..., 0], delta[..., 1]
    return (.317 * street + core)**2 + .75 * (.05 * street + core)**2 + .07 * street**2


def _cost(delta):
    # Preserve the block's mean emission as well as its individual lights.
    return _error(delta).mean(axis=-1) + 2 * _error(delta.mean(axis=-2))


def _candidate(target, flip):
    """Fit either two 2×4 halves or two 4×2 halves using a shared palette search."""
    halves = (target if flip else target.swapaxes(1, 2)).reshape(-1, 8, 2)
    distances = _error(_PALETTES[None, :, None, :, :] - halves[:, None, :, None, :])
    selectors = distances.argmin(axis=3)
    colors = _PALETTES[np.arange(len(_PALETTES))[None, :, None], selectors]
    choice = _cost(colors - halves[:, None]).argmin(axis=1)

    bases = _BASES[choice // 8].reshape(-1, 2, 2)
    pair = (bases[:, 0] << 3) | ((bases[:, 1] - bases[:, 0]) & 7)
    tables = ((choice[::2] % 8) << 5) | ((choice[1::2] % 8) << 2) | 2 | flip
    codes = selectors[np.arange(len(halves)), choice].reshape(-1, 4, 4)
    if flip:
        codes = codes.swapaxes(1, 2)
    codes = codes.reshape(-1, 16)
    bits = 1 << np.arange(16)
    packed = ((codes & 1) @ bits) | (((codes >> 1) @ bits) << 16)
    payload = packed.astype(">u4").view(np.uint8).reshape(-1, 4)
    return np.column_stack((pair, pair[:, 1], tables, payload)).astype(np.uint8)


def _refine(blocks, source, base, base_weight, bias):
    old = _decode(blocks)
    # Balance the photographic data against the already compressed close-up.
    target = (1 - base_weight) * source + base_weight * base
    target += (base[..., :1] > 0) * np.asarray(bias, np.float32)
    black = ((source.max(3) == 0) | (base.max(3) == 0)) & (old.max(3) == 0)
    best = _cost((old - target).reshape(-1, 16, 2))
    for flip in (0, 1):
        candidate = _candidate(target, flip)
        samples = _decode(candidate)
        score = _cost((samples - target).reshape(-1, 16, 2))
        use = (score < best) & ~np.any(black & (samples.max(3) > 0), axis=(1, 2))
        blocks[use] = candidate[use]
        best[use] = score[use]
    return blocks


def _blocks(image):
    return image.reshape(len(image) // 4, 4, -1, 4, 2).swapaxes(1, 2).reshape(-1, 4, 4, 2)


def refine_city_levels(data, streets):
    """Refine the 1024 through 128 wide levels in the generated KTX1 bytearray."""
    if streets.size != (8192, 4096):
        return
    offset = 64
    levels = []
    for _ in range(7):
        size = struct.unpack_from("<I", data, offset)[0]
        levels.append(np.frombuffer(data, np.uint8, size, offset + 4).reshape(-1, 8))
        offset += 4 + size

    # Each strip yields eight rows of the 1024-wide map, without decoding all
    # 8K texels at once. Each output texel averages two by two ETC blocks.
    raw = np.asarray(streets)
    cores = np.array([round(255 * (v / 255)**3) for v in range(256)], np.uint8)
    source = np.empty((512, 1024, 2), np.float32)
    base = np.empty_like(source)
    for y in range(0, 512, 8):
        rows = raw[y * 8:(y + 8) * 8]
        pixels = np.stack((rows, cores[rows]), axis=-1)
        source[y:y + 8] = pixels.reshape(8, 8, 1024, 8, 2).mean((1, 3), dtype=np.float32)
        decoded = _decode(levels[0][y * 4096:(y + 8) * 4096])
        base[y:y + 8] = decoded.reshape(8, 2, 1024, 2, 16, 2).mean((1, 3, 4), dtype=np.float32)

    # Fractions of one 8-bit code compensate sparse lights lost to quantization.
    # Taper both the influence of the close-up and the brightness correction
    # before blending into the unmodified 64-wide level.
    fits = ((.5, (.15, .27)), (.5, (.15, .27)), (.5, (0., .27)), (.3, (-.35, .20)))
    for level, (base_weight, bias) in enumerate(fits, 3):
        photo, close = _blocks(source), _blocks(base)
        lit = np.flatnonzero((photo + close).max(axis=(1, 2, 3)) > 0)
        for start in range(0, len(lit), 160):
            batch = lit[start:start + 160]
            levels[level][batch] = _refine(levels[level][batch], photo[batch], close[batch],
                                           base_weight, bias)
        source, base = (a.reshape(len(a) // 2, 2, -1, 2, 2).mean((1, 3)) for a in (source, base))
