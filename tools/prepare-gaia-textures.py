"""Rebuild Gaia's maps with Pillow and the Android SDK's etc1tool. City lights also use NumPy."""
import argparse
import io
import json
import struct
import subprocess
import tempfile
from bisect import bisect_left
from pathlib import Path
from urllib.parse import urljoin
from urllib.request import urlopen

from PIL import Image, ImageDraw, ImageFilter

NASA = "https://assets.science.nasa.gov/content/dam/science/esd/eo/"
MAPS = [
    ("surface", "images/bmng/bmng-base/july/world.200407.3x21600x10800.jpg", 8192),
    ("clouds", "https://raw.githubusercontent.com/voltura/voltura-worlds/"
               "065414079f6d4f6294d32a9806fec27e516ef47c/assets/orbit/earth-clouds-8192.tif", 4096),
    ("cities", "images/imagerecords/144000/144897/BlackMarble_2016_3km_gray.jpg", 8192),
]
NATURAL_EARTH = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/"
ANDES_CLOUDS = ("https://github.com/matteason/daily-cloud-maps/releases/download/"
                "2023-03-12/8192x4096-clouds.jpg")
# NASA's full July composite exceeds Pillow's default input limit.
Image.MAX_IMAGE_PIXELS = 21600 * 10800


def nasa_map(name, source, width, source_directory=None):
    if source_directory is None:
        with urlopen(urljoin(NASA, source), timeout=120) as response:
            original = io.BytesIO(response.read())
    else:
        original = source_directory / Path(source).name
    size = (width, width // 2)
    with Image.open(original) as image:
        if image.width < width or image.width != 2 * image.height:
            raise ValueError(f"Expected a global map at least {width} pixels wide: {source}")
        mode = "RGB" if name == "surface" else "L"
        image.draft(mode, size)
        return image.convert(mode).resize(size, Image.Resampling.LANCZOS)


def water_map(width, source_directory=None):
    # Rasterize at twice the output resolution and average fractional shoreline coverage.
    mask = Image.new("L", (2 * width, width), 255)
    draw = ImageDraw.Draw(mask)
    for layer, fill in (("land", 0), ("lakes", 255)):
        if source_directory is None:
            with urlopen(NATURAL_EARTH + f"ne_50m_{layer}.geojson", timeout=60) as response:
                shapes = json.load(response)
        else:
            shapes = json.loads((source_directory / f"{layer}.geojson").read_bytes())
        for feature in shapes["features"]:
            geometry = feature["geometry"]
            coordinates = geometry["coordinates"]
            polygons = [coordinates] if geometry["type"] == "Polygon" else coordinates
            for exterior, *holes in polygons:
                for ring, value in [(exterior, fill), *((hole, 255 - fill) for hole in holes)]:
                    pixels = [((lon + 180.) * width / 180., (90. - lat) * width / 180.) for lon, lat in ring]
                    draw.polygon(pixels, fill=value)
    return mask.resize((width, width // 2), Image.Resampling.BOX)


def fix_arctic_seam(surface):
    # The July Blue Marble composite has a pale streak on the Arctic date line.
    # Match the surrounding uniform ocean only in the affected strip and cap.
    degree = surface.width / 360
    half = round(2 * degree)
    end = round(6.5 * degree)
    sea = surface.getpixel((surface.width // 2, round(degree)))
    surface.paste(sea, (0, 0, surface.width, round(.25 * degree)))
    surface.paste(sea, (0, 0, half, end))
    surface.paste(sea, (surface.width - half, 0, surface.width, end))


def blend_andes_clouds(base, source_directory):
    width, height = base.size
    observation = nasa_map("clouds", ANDES_CLOUDS, width, source_directory)
    # The Blue Marble bank traces the Pacific coastline. Blend a VIIRS observation
    # across the entire weather system, matching its brightness to the existing atlas.
    def pixel(lon, lat):
        return round((lon + 180) * width / 360), round((90 - lat) * height / 180)

    weight = Image.new("L", base.size)
    ImageDraw.Draw(weight).ellipse([pixel(-101, 11), pixel(-50, -51)], fill=255)
    weight = weight.filter(ImageFilter.GaussianBlur(width * 2.2 / 360))
    return Image.composite(observation.point(lambda v: round(v * .69)), base, weight)


def blend_date_line_clouds(base):
    # The tropical Pacific composite cuts through cloud banks at 180 degrees.
    # Extend each edge by one degree, then crossfade the overlapping fronts.
    width, height = base.size
    degree = round(width / 360)
    span = 4 * degree
    extended = (span + degree, height)
    west = base.crop((width - span, 0, width, height)).resize(extended)
    east = base.crop((0, 0, span, height)).resize(extended)
    fade = Image.new("L", (extended[0], 1), 255)
    for x in range(2 * degree):
        t = (x + .5) / (2 * degree)
        fade.putpixel((x, 0), round(255 * t * t * (3 - 2 * t)))
    strip = Image.new("L", (2 * span, height))
    strip.paste(west)
    strip.paste(east, (span - degree, 0), fade.resize(extended))

    # Feather only the affected latitudes before generating the mip chain.
    mask = Image.new("L", (1, height))
    equator = height // 2
    mask.paste(255, (0, equator - 2 * degree, 1, equator + 19 * degree))
    mask = mask.filter(ImageFilter.GaussianBlur(degree)).resize((span, height))
    result = base.copy()
    result.paste(strip.crop((0, 0, span, height)), (width - span, 0), mask)
    result.paste(strip.crop((span, 0, 2 * span, height)), (0, 0), mask)
    return result


def mipmaps(image, *, floating=False):
    yield image
    if floating:
        image = image.convert("F")
    while image.width > 1:
        size = (image.width // 2, max(1, image.height // 2))
        image = image.resize(size, Image.Resampling.BOX)
        if floating:
            # Round only the exported copy. Repeated 8-bit BOX rounding makes
            # sparse lights progressively brighter in the lower resolutions.
            samples = memoryview(image.tobytes()).cast("f")
            yield Image.frombytes("L", size, bytes(map(round, samples)))
        else:
            yield image


def surface_mipmaps(surface):
    # Average reflected light in floating point. Export each level as sRGB
    # for the shader without feeding the quantized result into the next level.
    def linear(code):
        value = code / 255
        return value / 12.92 if value <= .04045 else ((value + .055) / 1.055) ** 2.4

    yield surface
    table = [linear(v) for v in range(256)]
    edges = [linear(v + .5) for v in range(255)]
    width, height = surface.size
    channels = [None] * 3
    while width > 1:
        width, height = width // 2, max(1, height // 2)
        size = width, height
        bands = []
        for i, channel in enumerate(channels):
            if channel is None:
                channel = surface.getchannel(i).point(table, mode="F")
            channels[i] = channel.resize(size, Image.Resampling.BOX)
            samples = memoryview(channels[i].tobytes()).cast("f")
            bands.append(Image.frombytes("L", size, bytes(bisect_left(edges, v) for v in samples)))
        yield Image.merge("RGB", bands)


def cloud_mipmaps(image):
    # Diffuse cloud light uses density squared, while glint also uses the mean.
    # Preserve both on minification without changing level 0 or the ETC format.
    yield image
    mean = image.convert("F")
    squared = image.point([v * v for v in range(256)], mode="F")
    while mean.width > 1:
        size = mean.width // 2, max(1, mean.height // 2)
        mean = mean.resize(size, Image.Resampling.BOX)
        squared = squared.resize(size, Image.Resampling.BOX)
        samples = memoryview(mean.tobytes()).cast("f")
        energy = memoryview(squared.tobytes()).cast("f")
        rms = Image.frombytes("L", size, bytes(round(v ** .5) for v in energy))
        density = Image.frombytes("L", size, bytes(map(round, samples)))
        # ETC shares one selector across RGB. Put green halfway between
        # red and blue so the encoder balances errors in the two signals.
        middle = bytes(round((v ** .5 + m) * .5) for v, m in zip(energy, samples))
        yield Image.merge("RGB", (rms, Image.frombytes("L", size, middle), density))


def city_mipmaps(streets):
    # Average the compact cores' radiance separately from the street network.
    cores = streets.point([round(255 * (value / 255) ** 3) for value in range(256)])
    for red, green in zip(mipmaps(streets, floating=True), mipmaps(cores, floating=True)):
        yield Image.merge("RGB", (red, green, green))


def encode(encoder, output, scratch, name, image):
    width, height = image.size
    levels = width.bit_length()
    # KTX 1, RGB8 ETC2. An ETC1 block is valid ETC2, mandatory in GLES 3.
    data = bytearray(b"\xabKTX 11\xbb\r\n\x1a\n")
    data += struct.pack("<13I", 0x04030201, 0, 1, 0, 0x9274, 0x1907,
                        width, height, 0, 0, 1, levels, 0)
    chain = {"surface": surface_mipmaps, "clouds": cloud_mipmaps,
             "cities": city_mipmaps, "water": mipmaps}
    for mip in chain[name](image):
        mip.convert("RGB").save(scratch / "level.png")
        subprocess.run([encoder, scratch / "level.png", "--encodeNoHeader", "-o", scratch / "level.etc"], check=True)
        level = (scratch / "level.etc").read_bytes()
        assert len(level) == ((mip.width + 3) // 4) * ((mip.height + 3) // 4) * 8
        data += struct.pack("<I", len(level)) + level
    if name == "cities":
        from gaia_city_lights import refine_city_levels
        refine_city_levels(data, image)
    (output / (name + ".ktx")).write_bytes(data)


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("etc1tool", help="path to etc1tool in Android SDK platform-tools")
    args.add_argument("--source-dir", type=Path, help="read the four source images, land.geojson and lakes.geojson here")
    args.add_argument("--only", choices=("surface", "clouds", "cities", "water"), help="rebuild one map")
    options = args.parse_args()
    output = Path(__file__).resolve().parents[1] / "app/src/main/assets/gaia"
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for name, source, width in MAPS:
            if options.only and options.only != name:
                continue
            image = nasa_map(name, source, width, options.source_dir)
            if name == "surface":
                fix_arctic_seam(image)
            elif name == "clouds":
                image = blend_andes_clouds(image, options.source_dir)
                image = blend_date_line_clouds(image)
            encode(options.etc1tool, output, Path(tmp), name, image)
        if options.only in (None, "water"):
            encode(options.etc1tool, output, Path(tmp), "water", water_map(4096, options.source_dir))
