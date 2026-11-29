# Earth imagery

Gaia uses NASA maps for the Earth's surface, clouds and city lights, and Natural Earth polygons for the water mask. The app ships these maps as ETC textures with precomputed mipmaps.

- **Surface** — July 2004, *Blue Marble Next Generation*. Reto Stöckli, NASA Earth Observatory. [Source image](https://assets.science.nasa.gov/content/dam/science/esd/eo/images/bmng/bmng-base/july/world.200407.3x21600x10800.jpg)
- **Clouds** — MODIS composite, *The Blue Marble*. Reto Stöckli and Robert Simmon, NASA Goddard Space Flight Center. [NASA imagery](https://science.nasa.gov/earth/earth-observatory/the-blue-marble-true-color-global-imagery-at-1km-resolution/) · [Archived 8,192-pixel source TIFF](https://raw.githubusercontent.com/voltura/voltura-worlds/065414079f6d4f6294d32a9806fec27e516ef47c/assets/orbit/earth-clouds-8192.tif)
- **Cities** — 2016 grayscale *Black Marble*. Joshua Stevens, NASA Earth Observatory, using Suomi NPP VIIRS data from Miguel Román, NASA Goddard Space Flight Center. [NASA night-light maps](https://science.nasa.gov/earth/earth-observatory/earth-at-night/maps/) · [Source image](https://assets.science.nasa.gov/content/dam/science/esd/eo/images/imagerecords/144000/144897/BlackMarble_2016_3km_gray.jpg)
- **Water** — rasterized land and lake polygons from Natural Earth 1:50 million-scale data, release 5.1.2. [Source data](https://github.com/nvkelso/natural-earth-vector/tree/v5.1.2/geojson) · [Public-domain terms](https://www.naturalearthdata.com/about/terms-of-use/)
