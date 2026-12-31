// Run the production GLES shaders with WebGL 2. See tests/README.md.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const upstream = path.resolve(process.argv[2]);
const { chromium } = require(require.resolve('playwright', { paths: [upstream] }));
const assets = path.resolve(__dirname, '../app/src/main/assets');
const readShader = name => fs.readFileSync(path.join(assets, 'shaders', name), 'utf8');
const shader = name => readShader(name).replace(/^#include "([^"]+)"$/gm, (_, include) => readShader(include));

async function main() {
    const browser = await chromium.launch({ executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH,
        args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
    try {
        const page = await browser.newPage();
        await page.addScriptTag({ path: path.join(__dirname, 'home-colours.js') });
        await page.addScriptTag({ path: path.join(__dirname, 'canyon-mesh.js') });
        await page.addScriptTag({ path: path.join(__dirname, 'canyon-feedback.js') });
        await page.addScriptTag({ path: path.join(__dirname, 'canyon-optics.js') });
        await page.addScriptTag({ path: path.join(__dirname, 'visualizer-glare.js') });
        await page.addScriptTag({ path: path.join(__dirname, 'addon-scenes.js') });
        const result = await page.evaluate(async ({ shaders, maps, home, months, addons, allseeingShapes, modularLayout }) => {
            const canvas = document.createElement('canvas');
            const gl = canvas.getContext('webgl2', { alpha: false, antialias: false, preserveDrawingBuffer: true });
            function compile(type, source) {
                const s = gl.createShader(type);
                gl.shaderSource(s, source);
                gl.compileShader(s);
                if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(s));
                return s;
            }
            function program(vertex, fragment) {
                const p = gl.createProgram();
                gl.attachShader(p, compile(gl.VERTEX_SHADER, vertex));
                gl.attachShader(p, compile(gl.FRAGMENT_SHADER, fragment));
                gl.linkProgram(p);
                if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(p));
                gl.useProgram(p);
                return name => gl.getUniformLocation(p, name);
            }
            canvas.width = 64;
            canvas.height = 32;
            gl.viewport(0, 0, 64, 32);
            const music = program(shaders[0], shaders[1]);
            gl.uniform1f(music('_Alpha'), 1);
            const pixels = [];
            for (const [x,y,t] of [[1,1,0],[32,8,1],[40,24,31],[60,30,1200]]) {
                gl.uniform1f(music('_DayTime'), t);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
                const pixel = new Uint8Array(4);
                gl.readPixels(x, y, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, pixel);
                pixels.push(Array.from(pixel));
            }
            const purpleAt = time => {
                gl.uniform1f(music('_DayTime'), time);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
                const rgba = new Uint8Array(4);
                gl.readPixels(32, 29, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, rgba);
                return rgba;
            };
            const midnight = purpleAt(0), dawn = purpleAt(600), noon = purpleAt(1200);
            const nextMidnight = purpleAt(2400);
            if (midnight.some((v,c)=>v!==nextMidnight[c]) || noon[2]-midnight[2]<10 ||
                    !(midnight[2]<dawn[2] && dawn[2]<noon[2]))
                throw Error('Purple wave lighting must brighten through noon and wrap continuously');
            const location = program(shaders[2], shaders[3]);
            const etc = gl.getExtension('WEBGL_compressed_texture_etc');
            if (!etc) throw Error('Renderer needs ETC2 RGB support for the Gaia check');
            for (const [i, name] of ['uSurface','uClouds','uCities','uWater'].entries()) {
                const data = Uint8Array.from(atob(maps[i]), c => c.charCodeAt(0));
                const header = new DataView(data.buffer);
                let width = header.getUint32(36,true), height = header.getUint32(40,true), next = 64;
                gl.activeTexture(gl.TEXTURE0 + i);
                gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
                for (let level=0; level<header.getUint32(56,true); level++) {
                    const size = header.getUint32(next,true);
                    next += 4;
                    gl.compressedTexImage2D(gl.TEXTURE_2D,level,etc.COMPRESSED_RGB8_ETC2,width,height,0,data.subarray(next,next+size));
                    next += size;
                    width = Math.max(1,width >> 1);
                    height = Math.max(1,height >> 1);
                }
                gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
                gl.uniform1i(location(name),i);
            }
            canvas.width = 640;
            canvas.height = 360;
            gl.viewport(0,0,640,360);
            const tangent = Math.tan(30.76*Math.PI/360);
            gl.uniform3f(location('uProjection'),16/9*tangent,tangent,16/9*tangent);
            gl.uniform1f(location('uDistance'),7.12);
            gl.uniform2f(location('uSunAngles'),.009,.131);
            gl.uniform2f(location('uSubsolar'),.75*Math.PI-.009,.131);
            gl.uniform3f(location('uCameraUp'),0,1,0);
            gl.uniform2f(location('uGain'),1,1);
            gl.uniform4f(location('uEarthLighting'),.038,2.176,.058,.036);
            gl.uniform2f(location('uEarthTone'),1.16,3.289);
            gl.uniform2f(location('uCloudLighting'),.305,.353);
            gl.uniform3f(location('uStarLight'),.000194,2.1493,.217);
            gl.uniform2f(location('uGlintPower'),10,20);
            function camera(x, y, z) {
                gl.uniform3f(location('uEyeDirection'), x, y, z);
                gl.uniform3f(location('uForward'), -x, -y, -z);
            }
            function frame(angle) {
                camera(Math.cos(.821+angle), -.04, Math.sin(.821+angle));
                gl.drawArrays(gl.TRIANGLES,0,3);
                const out = new Uint8Array(640*360*4);
                gl.readPixels(0,0,640,360,gl.RGBA,gl.UNSIGNED_BYTE,out);
                let bright = 0, sky = 0, darkSky = 0;
                for (let i=0; i<640*360; i++) {
                    const x = i%640, y = Math.floor(i/640), level = Math.max(...out.subarray(i*4,i*4+3));
                    if ((x-327)**2 + (y-183)**2 < 90**2 && level>35) bright++;
                    if (x<160 || x>480) { sky++; if(level<10) darkSky++; }
                }
                return {bright, sky, darkSky};
            }
            const day = frame(0), image = canvas.toDataURL(), night = frame(2.0);
            // Known solstice subsolar positions (see GaiaSunCheck). Look down at the
            // same two cities in both seasons and isolate their actual mapped lamps.
            gl.viewport(0,0,9,9);
            gl.uniform3f(location('uProjection'),.012,.012,.012);
            gl.uniform1f(location('uDistance'),1.08);
            gl.uniform4f(location('uEarthLighting'),0,0,0,0);
            gl.uniform2f(location('uCloudLighting'),0,0);
            const radians = Math.PI / 180;
            for (const [june,lon,lat] of [[true,.464510,23.437826], [false,179.483853,-23.436705]]) {
                const dec = radians * lat;
                gl.uniform2f(location('uSubsolar'),radians*lon,dec);
                for (const [city,east,north,isDay] of [['Tokyo',139.76,35.68,!june], ['São Paulo',-46.63,-23.55,june]]) {
                    // In this fixture, shot +X points at the sun, +Y north and -Z east.
                    const h = radians*(east-lon), p = radians*north;
                    const x = Math.sin(p)*Math.sin(dec) + Math.cos(p)*Math.cos(dec)*Math.cos(h);
                    const y = Math.sin(p)*Math.cos(dec) - Math.cos(p)*Math.sin(dec)*Math.cos(h);
                    const z = -Math.cos(p)*Math.sin(h);
                    camera(x,y,z);
                    for (const follow of [0,1]) {
                        gl.uniform1i(location('uFollowSun'),follow);
                        gl.uniform2f(location('uSunAngles'),follow ? -Math.atan2(z,x) : 0,0);
                        gl.drawArrays(gl.TRIANGLES,0,3);
                        const pixel = new Uint8Array(4);
                        gl.readPixels(4,4,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
                        if (isDay ? pixel[0]>2 : pixel[0]<15 || pixel[0]<pixel[2]+7)
                            throw Error(city+' city lights at '+(june?'June noon':'December midnight')+' UTC: '+pixel);
                    }
                }
            }
            gl.uniform1i(location('uFollowSun'),0);
            // Madrid and a smaller settlement south of it use the same emission atlas.
            // Hold the exposure and material constant from local noon through night.
            gl.uniform2f(location('uSunAngles'),0,0);
            gl.uniform4f(location('uEarthLighting'),.038,2.176,0,0);
            function iberianLights(east, north, hourAngle, distance=1.08, aperture=.012) {
                const h = radians*hourAngle, p = radians*north;
                camera(Math.cos(p)*Math.cos(h),Math.sin(p),-Math.cos(p)*Math.sin(h));
                gl.uniform2f(location('uSubsolar'),radians*(east-hourAngle),0);
                gl.uniform1f(location('uDistance'),distance);
                gl.uniform3f(location('uProjection'),aperture,aperture,aperture);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const pixel = new Uint8Array(4);
                gl.readPixels(4,4,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
                return pixel;
            }
            const madrid = iberianLights(-3.7,40.4,130), town = iberianLights(-4,39.82,130);
            const orbit = iberianLights(-3.7,40.4,130,1.7,.06);
            if (madrid[0] < 2*town[0] || madrid[2]/madrid[0] < town[2]/town[0]+.15
                    || orbit[0] < 15 || iberianLights(-30,39,130)[0] > 2)
                throw Error('Gaia night-light core, outer settlement or filtered city: '+[madrid,town,orbit]);
            function linearLuminance(pixel) {
                const linear = c => c <= .04045 ? c/12.92 : ((c+.055)/1.055)**2.4;
                return .2126*linear(pixel[0]/255)+.7152*linear(pixel[1]/255)+.0722*linear(pixel[2]/255);
            }
            const sunlit = linearLuminance(iberianLights(-3.1,40.5,0));
            const orbitalLand = linearLuminance(iberianLights(-3.1,40.5,0,1.7,.06));
            if (linearLuminance(madrid) > .65*sunlit || linearLuminance(town) > .12*sunlit
                    || linearLuminance(orbit) > .65*orbitalLand)
                throw Error('Gaia night lights overpower the sunlit Spanish plateau at the same exposure');
            const duskCore = iberianLights(-3.7,40.4,94)[0], duskTown = iberianLights(-4,39.82,94)[0];
            if (duskCore/madrid[0] < duskTown/town[0]+.2 || duskCore >= madrid[0] || duskTown >= town[0])
                throw Error('Gaia dense lights should emerge earlier in twilight: '+[duskCore,duskTown]);
            // Put the sun and camera overhead. Open water and lakes must share its
            // reflection, including where the land mask crosses the longitude seam.
            camera(1,0,0);
            gl.uniform2f(location('uSunAngles'),0,0);
            gl.uniform4f(location('uEarthLighting'),0,0,.025,0);
            for (const [place,lon,lat,water] of [
                ['Lake Victoria',33,-1,true], ['Kenyan highlands',35.5,-1,false],
                ['Pacific',-145,0,true], ['Chukotka 179.7°E',179.7,66.5,false],
                ['Chukotka 179.7°W',-179.7,66.5,false],
            ]) {
                gl.uniform2f(location('uSubsolar'),radians*lon,radians*lat);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const pixel = new Uint8Array(4);
                gl.readPixels(4,4,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
                if (water ? pixel[0]<75 : pixel[0]>25) throw Error(place+' water reflection: '+pixel);
            }
            // Look straight down on the cloud bank in 1b. At this altitude, each
            // pixel covers one cloud texel on either side of the date line at 13°S.
            gl.viewport(0,0,2,16);
            gl.uniform1f(location('uDistance'),1.08);
            gl.uniform3f(location('uProjection'),.0193,.158,.0193);
            gl.uniform2f(location('uSubsolar'),Math.PI,-13.1*radians);
            gl.uniform4f(location('uEarthLighting'),0,0,0,0);
            gl.uniform2f(location('uCloudLighting'),.305,.353);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const cloudStrip = new Uint8Array(2*16*4);
            gl.readPixels(0,0,2,16,gl.RGBA,gl.UNSIGNED_BYTE,cloudStrip);
            let cloudStep = 0, cloudPeak = 0;
            for (let i=0; i<cloudStrip.length; i+=8) {
                cloudStep += Math.abs(cloudStrip[i] - cloudStrip[i+4]);
                cloudPeak = Math.max(cloudPeak,cloudStrip[i],cloudStrip[i+4]);
            }
            if (cloudStep/16 > 45 || cloudPeak < 80)
                throw Error('Gaia Pacific cloud bank at the date line: '+[cloudStep/16,cloudPeak]);
            // With a uniform sunlit cloud layer and no ground, stars or air glow,
            // the ray should keep seeing clouds past radius 1 up to radius 1.0022.
            gl.activeTexture(gl.TEXTURE1);
            const cloudMap = gl.getParameter(gl.TEXTURE_BINDING_2D);
            const overcast = gl.createTexture();
            gl.bindTexture(gl.TEXTURE_2D,overcast);
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array([255,255,255,255]));
            gl.viewport(0,0,1,1);
            gl.uniform2f(location('uGain'),0,1);
            gl.uniform1f(location('uDistance'),4);
            gl.uniform3f(location('uProjection'),.00001,.00001,.00001);
            camera(0,0,1);
            const cloudLimb = [.9998,1.0011,1.0026].map(impact => {
                const angle = Math.asin(impact/4);
                gl.uniform3f(location('uForward'),Math.sin(angle),0,-Math.cos(angle));
                gl.drawArrays(gl.TRIANGLES,0,3);
                const pixel = new Uint8Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
                return pixel[0];
            });
            if (cloudLimb[0] < 100 || Math.abs(cloudLimb[0]-cloudLimb[1]) > 15 || cloudLimb[2] > 1)
                throw Error('Gaia cloud deck at the solid limb: '+cloudLimb);
            gl.bindTexture(gl.TEXTURE_2D,cloudMap);
            gl.deleteTexture(overcast);
            // 8b at phase .046. In the 596 × 335 reference the bright arc
            // spans 159–163 degrees at a local contrast of 20 codes.
            const aperture8b = Math.tan(35.537*radians/2);
            gl.viewport(0,0,596,335);
            gl.uniform3f(location('uProjection'),16/9*aperture8b,aperture8b,16/9*aperture8b);
            gl.uniform3f(location('uEyeDirection'),-.205222,-.221884,-.953276);
            gl.uniform1f(location('uDistance'),8.688979);
            gl.uniform3f(location('uForward'),.088,.205,.975);
            gl.uniform3f(location('uCameraUp'),-.802,.596,-.053);
            gl.uniform2f(location('uSunAngles'),93.6*radians,11.6*radians);
            gl.uniform4f(location('uEarthLighting'),.587,1.685,.058,.036);
            gl.uniform2f(location('uEarthTone'),1.16,1.149);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const crescent = new Uint8Array(596*335*4);
            gl.readPixels(0,0,596,335,gl.RGBA,gl.UNSIGNED_BYTE,crescent);
            let arc = 0;
            for (let degree=0; degree<360; degree++) {
                const dx = Math.cos(degree*radians), dy = Math.sin(degree*radians);
                const luma = radius => {
                    const x = Math.round(251+radius*dx), y = Math.round(123+radius*dy);
                    const i = 4*(y*596+x);
                    return .2126*crescent[i]+.7152*crescent[i+1]+.0722*crescent[i+2];
                };
                const inside = luma(53), outside = luma(69);
                let contrast = 0;
                for (let r=57; r<=65; r+=.25) {
                    const floor = inside+(outside-inside)*(r-53)/16;
                    contrast = Math.max(contrast,luma(r)-floor);
                }
                if (contrast > 20) arc++;
            }
            // Allow for native pixel sampling here versus the rescaled recording.
            if (arc < 150 || arc > 175) throw Error('Gaia 8b crescent spans '+arc+' degrees before glare');
            gl.uniform3f(location('uCameraUp'),0,1,0);
            gl.uniform2f(location('uEarthTone'),1.16,3.289);
            gl.uniform2f(location('uGain'),1,1);
            gl.uniform4f(location('uEarthLighting'),.038,2.176,.058,.036);
            gl.uniform2f(location('uCloudLighting'),.305,.353);
            // A wide off-centre shot still needs to show Earth on a phone.
            canvas.width = 240;
            canvas.height = 532;
            gl.viewport(0,0,240,532);
            camera(0,0,1);
            gl.uniform1f(location('uDistance'),9.8);
            gl.uniform3f(location('uForward'),.37,0,-1);
            gl.uniform2f(location('uSunAngles'),Math.PI/2,0);
            gl.uniform2f(location('uSubsolar'),Math.PI/4,0);
            function litArea(limit) {
                gl.uniform3f(location('uProjection'),.225,.5,limit);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const pixels = new Uint8Array(240*532*4);
                gl.readPixels(0,0,240,532,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
                let count = 0;
                for (let i=0; i<pixels.length; i+=4) if (pixels[i+2]>25) count++;
                return count;
            }
            if (litArea(.57) < litArea(.225) + 1500) throw Error('Portrait crop lost the Gaia limb');
            // Isolate the direct disc from the sunlit air as it crosses the true horizon.
            gl.activeTexture(gl.TEXTURE4);
            gl.getExtension('EXT_color_buffer_float');
            gl.uniform1f(location('uDistance'), 4.);
            gl.uniform3f(location('uProjection'),.012,.012,.012);
            for (const format of [gl.RGBA16F, gl.RGBA8]) {
                target(48,48,format);
                gl.viewport(0,0,48,48);
                gl.uniform4f(location('uEarthLighting'),.038,0,.058,.036);
                const fixed = format === gl.RGBA8;
                const data = fixed ? new Uint8Array(48*48*4) : new Float32Array(48*48*4);
                const glareAt = separation => {
                    const angle = Math.asin(.25) + separation;
                    gl.uniform3f(location('uForward'),0,Math.sin(angle),-Math.cos(angle));
                    gl.uniform2f(location('uSunAngles'),-Math.PI/2,angle);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    gl.readPixels(0,0,48,48,gl.RGBA,fixed ? gl.UNSIGNED_BYTE : gl.FLOAT,data);
                    let share = 0;
                    for (let i=3; i<data.length; i+=4) share += data[i];
                    return fixed ? share/255 : share;
                };
                let previous = 0;
                for (const separation of [-.008,-.002,0,.002,.008]) {
                    const visible = glareAt(separation);
                    if (separation === -.008 ? visible !== 0 : visible <= previous)
                        throw Error('Gaia solar disc jumped at the horizon: '+visible+' after '+previous);
                    const angle = Math.asin(.25) + separation;
                    for (let y=0; y<48; y++) for (let x=0; x<48; x++) {
                        const px = ((x+.5)/24-1)*.012, py = ((y+.5)/24-1)*.012;
                        const z = -Math.cos(angle)+py*Math.sin(angle);
                        const impactSquared = 16*(1-z*z/(1+px*px+py*py));
                        if (impactSquared < 1 && data[4*(y*48+x)+3] !== 0)
                            throw Error('Gaia solar disc leaked through Earth at '+[separation,x,y]);
                    }
                    previous = visible;
                }
                // The lit rim can seed glare just before the disc itself clears Earth.
                gl.uniform4f(location('uEarthLighting'),.038,2.176,.058,.036);
                if (glareAt(-.008) <= 0) throw Error('Gaia sunrise lost the lit rim before first contact');
            }
            gl.bindFramebuffer(gl.FRAMEBUFFER,null);
            canvas.width = 640;
            canvas.height = 360;
            gl.viewport(0,0,640,360);
            gl.uniform3f(location('uProjection'),16/9*tangent,tangent,16/9*tangent);
            gl.uniform2f(location('uSunAngles'),.009,.131);
            gl.uniform2f(location('uSubsolar'),Math.PI/2-.009,.131);
            // A longitude wrap inside a pixel quad must not select the coarsest Earth mip.
            // Compare a green reference to a texture with red lower mips through the same lighting.
            gl.activeTexture(gl.TEXTURE0);
            const surfaces = [gl.createTexture(), gl.createTexture()];
            for (const [index, texture] of surfaces.entries()) {
                gl.bindTexture(gl.TEXTURE_2D, texture);
                for (let level=0; level<7; level++) {
                    const w=64>>level, h=Math.max(1, 32>>level), data=new Uint8Array(w*h*4);
                    for (let i=0; i<data.length; i+=4) data[i+(index && level ? 0 : 1)] = 255;
                    gl.texImage2D(gl.TEXTURE_2D,level,gl.RGBA8,w,h,0,gl.RGBA,gl.UNSIGNED_BYTE,data);
                }
            }
            for (const unit of [gl.TEXTURE1, gl.TEXTURE2, gl.TEXTURE3]) {
                gl.activeTexture(unit);
                gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
                gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array(4));
            }
            gl.uniform1f(location('uDistance'),4);
            for (const longitude of [-.006, 0, .006]) {
                camera(longitude, .7, -1);
                gl.activeTexture(gl.TEXTURE0);
                const [reference, seam] = surfaces.map(texture => {
                    gl.bindTexture(gl.TEXTURE_2D, texture);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    const row = new Uint8Array(32*4);
                    gl.readPixels(304,180,32,1,gl.RGBA,gl.UNSIGNED_BYTE,row);
                    return row;
                });
                if (seam.some((value, i) => Math.abs(value - reference[i]) > 2))
                    throw Error('Gaia longitude seam selected a lower mip');
            }
            // Compare the same patch of green ground with and without its albedo. This
            // isolates terrain visibility from the air above it as the sun passes below the horizon.
            camera(0,0,1);
            gl.bindTexture(gl.TEXTURE_2D, surfaces[0]);
            function groundContrast(sunHeight) {
                gl.uniform2f(location('uSunAngles'), Math.asin(sunHeight), 0);
                const green = [0, .038].map(albedo => {
                    gl.uniform4f(location('uEarthLighting'), albedo, 2.176, .058, .036);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    const pixel = new Uint8Array(4);
                    gl.readPixels(320,180,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
                    return pixel[1];
                });
                return green[1] - green[0];
            }
            const twilight = groundContrast(-.03), deepNight = groundContrast(-.4);
            if (twilight < deepNight + 6 || deepNight > 6)
                throw Error('Gaia ground contrast at twilight / night: ' + twilight + ' / ' + deepNight);
            // A flat, dark patch should still contain neighbouring shades after dimmed wallpaper capture.
            gl.uniform4f(location('uEarthLighting'),.33,0,0,0);
            const shadowRows = [1,1,0].map(hdr => {
                gl.uniform1i(location('uHdr'),hdr);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const row = new Uint8Array(48*4);
                gl.readPixels(296,180,48,1,gl.RGBA,gl.UNSIGNED_BYTE,row);
                return row.filter((_,i) => i%4 === 1);
            });
            const dimmed = new Set(shadowRows[0].map(g => Math.round(.345*g)));
            if (dimmed.size < 2 || shadowRows[0].some((v,i) => v !== shadowRows[1][i]))
                throw Error('Gaia dark ground lost its steady subpixel shading');
            if (Math.max(...shadowRows[2]) - Math.min(...shadowRows[2]) > 1)
                throw Error('Gaia added HDR shadow noise to an SDR scene');
            // A clear ocean should have one smooth highlight around the reflected sun.
            gl.activeTexture(gl.TEXTURE3);
            gl.uniform3f(location('uProjection'),.08*16/9,.08,.08*16/9);
            gl.uniform2f(location('uSunAngles'),Math.PI/2,0);
            gl.uniform4f(location('uEarthLighting'),0,0,.025,.025);
            gl.uniform2f(location('uGain'),0,1);
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,
                new Uint8Array([255,0,0,255]));
            gl.drawArrays(gl.TRIANGLES,0,3);
            const oceanRow = new Uint8Array(320*4);
            gl.readPixels(160,180,320,1,gl.RGBA,gl.UNSIGNED_BYTE,oceanRow);
            if (oceanRow[160*4] < Math.max(oceanRow[0],oceanRow[319*4]) + 8)
                throw Error('Gaia ocean lost its sun reflection');
            for (let x = 1; x < 320; x++) {
                const delta = oceanRow[x*4] - oceanRow[(x-1)*4];
                if ((x < 160 ? delta : -delta) < -1)
                    throw Error('Gaia ocean highlight contains a stripe at pixel '+x);
            }
            // Isolate the reflected beam at normal incidence for a daylight and a polar reference white.
            const peak = new Uint8Array(4);
            for (const [white, expected] of [[3.289,[97,79,71]], [.889,[174,148,135]]]) {
                gl.uniform2f(location('uEarthTone'),1.16,white);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(320,180,1,1,gl.RGBA,gl.UNSIGNED_BYTE,peak);
                if (expected.some((value,i) => Math.abs(value-peak[i]) > 2))
                    throw Error('Gaia ocean reflection at reference white '+white+': '+peak);
            }
            // In 6b a thicker cloud top brightens the glint even while it hides
            // more of the water. Isolate that beam at normal incidence.
            gl.uniform2f(location('uCloudLighting'),.098,.143);
            gl.uniform2f(location('uEarthTone'),.5,.889);
            gl.activeTexture(gl.TEXTURE1);
            const glint = [153,204].map(cloud => {
                gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,
                    new Uint8Array([cloud,cloud,cloud,255]));
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(320,180,1,1,gl.RGBA,gl.UNSIGNED_BYTE,peak);
                return peak[1];
            });
            if (glint[1] < glint[0]+3) throw Error('Gaia 6b darkened the glint under thickening cloud: '+glint);
            gl.uniform2f(location('uEarthTone'),1.16,3.289);
            // Both sides of a coast must disappear behind a dense bank, even for
            // shot 6b's low cloud brightness and blend. Thin cover still transmits detail.
            for (const [brightness,blend] of [[.098,.143],[.305,.353]]) {
                gl.uniform2f(location('uCloudLighting'),brightness,blend);
                for (const water of [0,255]) {
                    gl.activeTexture(gl.TEXTURE3);
                    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,
                        new Uint8Array([water,0,0,255]));
                    gl.activeTexture(gl.TEXTURE1);
                    const contrast = [0,128,224,255].map(cloud => {
                        gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,
                            new Uint8Array([cloud,0,0,255]));
                        const green = [0,1].map(surface => {
                            gl.uniform4f(location('uEarthLighting'),surface*.038,0,surface*.025,surface*.025);
                            gl.drawArrays(gl.TRIANGLES,0,3);
                            gl.readPixels(320,180,1,1,gl.RGBA,gl.UNSIGNED_BYTE,peak);
                            return peak[1];
                        });
                        return green[1]-green[0];
                    });
                    if (!(contrast[0]>contrast[1] && contrast[1]>contrast[2] && contrast[2]>=0 && contrast[3]===0))
                        throw Error('Gaia surface visible under clouds: '+[water,blend,contrast]);
                }
            }
            // Look straight down on an overcast patch as the Sun rises. Only close clouds
            // should catch warm light while the ground is still on the night side.
            gl.viewport(0,0,65,65);
            gl.uniform4f(location('uEarthLighting'),0,0,0,0);
            gl.uniform2f(location('uCloudLighting'),.305,1);
            for (const height of [-.12,-.025,.4]) {
                gl.uniform2f(location('uSunAngles'),Math.asin(height),0);
                const [close,far] = [1.3,4].map(distance => {
                    gl.uniform1f(location('uDistance'),distance);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    gl.readPixels(32,32,1,1,gl.RGBA,gl.UNSIGNED_BYTE,peak);
                    return Array.from(peak);
                });
                const gain = close.slice(0,3).map((value,c) => value-far[c]);
                if (height === -.025 ? gain[0] < 8 || gain[0] <= gain[2] : gain.some(v => Math.abs(v)>1))
                    throw Error('Gaia cloud-top light at solar height '+height+': '+gain);
            }
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array(4));
            // With identical water everywhere, move the globe under a fixed reflection.
            // Only the shoulders of the close highlight should vary with geography.
            gl.uniform4f(location('uEarthLighting'),0,0,.025,0);
            for (const [distance,sun,patches] of [[1.3,1.2,true],[1.3,Math.PI/2,false],[4,1.2,false]]) {
                gl.uniform1f(location('uDistance'),distance);
                gl.uniform2f(location('uSunAngles'),sun,0);
                const red = [];
                for (let meridian = 0; meridian < 360; meridian += 30) {
                    gl.uniform2f(location('uSubsolar'),meridian*radians,0);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    gl.readPixels(32,32,1,1,gl.RGBA,gl.UNSIGNED_BYTE,peak);
                    red.push(peak[0]);
                }
                const span = Math.max(...red) - Math.min(...red);
                if (patches ? span < 3 || span > 28 : span > 1)
                    throw Error('Gaia ocean at distance '+distance+' and sun angle '+sun+': '+red);
            }
            gl.uniform2f(location('uSubsolar'),Math.PI/2-.009,.131);
            gl.viewport(0,0,640,360);
            gl.uniform2f(location('uCloudLighting'),.305,.353);
            gl.activeTexture(gl.TEXTURE3);
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array(4));
            // At grazing twilight a single atmospheric crest crosses the solid Earth's edge.
            // Sample the air alone, with the centre ray tangent and the sun on the local horizon.
            gl.uniform3f(location('uForward'),0,.25,-Math.sqrt(15)/4);
            gl.uniform3f(location('uProjection'),.015*16/9,.015,.015*16/9);
            gl.uniform2f(location('uSunAngles'),0,0);
            gl.uniform4f(location('uEarthLighting'),0,2.176,0,0);
            gl.uniform2f(location('uGain'),0,1);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const limb = new Uint8Array(48*4);
            gl.readPixels(320,170,1,48,gl.RGBA,gl.UNSIGNED_BYTE,limb);
            const green = Array.from({length:48}, (_,i) => limb[4*i+1]);
            const dip = Math.max(...green.map((v,i) => Math.min(Math.max(...green.slice(0,i+1)),
                    Math.max(...green.slice(i))) - v));
            if (Math.max(...green) < 25 || dip > 8)
                throw Error('Gaia twilight rim split into two outlines: ' + green);
            // Shot 4a at the tour midpoint. The sky seen over the ground fades from blue
            // at the terminator (GL row 132) into darkness at 3.4 degrees below it (row 95).
            const duskField = Math.tan(4.631*Math.PI/360);
            gl.uniform3f(location('uProjection'),duskField*16/9,duskField,duskField*16/9);
            gl.uniform3f(location('uEyeDirection'),-.580709,.723753,.374433);
            gl.uniform3f(location('uForward'),.463130,-.704296,-.538846);
            gl.uniform3f(location('uCameraUp'),-.152583,.535378,-.830473);
            gl.uniform1f(location('uDistance'),4.962008);
            gl.uniform2f(location('uSunAngles'),310.399*Math.PI/180,11.6*Math.PI/180);
            gl.uniform4f(location('uEarthLighting'),0,1.391,0,0);
            gl.uniform2f(location('uEarthTone'),1.04,2.689);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const dusk = new Uint8Array(38*4);
            gl.readPixels(384,95,1,38,gl.RGBA,gl.UNSIGNED_BYTE,dusk);
            const shadow = dusk.slice(0,3), horizon = dusk.slice(-4,-1);
            if (Math.max(...shadow) > 6 || horizon[2] < horizon[0]+6)
                throw Error('Gaia atmosphere lost its twilight falloff: ' + shadow + ' to ' + horizon);
            // Flight 4b looks through the Earth's shadow. Sample a strip of air above
            // unlit ground so clouds, city lights and surface albedo cannot mask a colour stripe.
            const flyoverField = Math.tan(15.246*radians/2);
            gl.viewport(0,0,600,270);
            gl.uniform3f(location('uProjection'),600/270*flyoverField,flyoverField,600/270*flyoverField);
            gl.uniform3f(location('uEyeDirection'),-.974005,.213124,.067931);
            gl.uniform3f(location('uForward'),.935038,-.023642,-.351073);
            gl.uniform3f(location('uCameraUp'),-.279242,.555903,-.781399);
            gl.uniform1f(location('uDistance'),2.595);
            gl.uniform2f(location('uSunAngles'),326.799*radians,27.2*radians);
            gl.uniform2f(location('uEarthTone'),1.02,2.689);
            gl.uniform2f(location('uCloudLighting'),0,0);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const shadowStrip = new Uint8Array(30*4);
            gl.readPixels(350,108,1,30,gl.RGBA,gl.UNSIGNED_BYTE,shadowStrip);
            // A dense integration of this strip has at most two codes of red over green.
            if (shadowStrip[4*29] < shadowStrip[0]+20
                    || shadowStrip.some((v,i) => i%4 === 0 && v > shadowStrip[i+1]+4))
                throw Error('Gaia atmosphere has a separate colour band at the edge of night');
            gl.viewport(0,0,640,360);
            gl.uniform2f(location('uCloudLighting'),.305,.353);
            gl.uniform2f(location('uGain'),1,1);
            // The 7a sunrise from the recorded tour. At x=220 the Earth's edge is y=196
            // (GL origin). The warm band extends inward and fades into the dark planet.
            const sunriseField = Math.tan(13.522*Math.PI/360);
            gl.uniform3f(location('uProjection'),16/9*sunriseField,sunriseField,16/9*sunriseField);
            gl.uniform3f(location('uEyeDirection'),-.10417,-.36817,-.92373);
            gl.uniform3f(location('uForward'),-.04890,.21466,.97564);
            gl.uniform3f(location('uCameraUp'),-.67993,-.72215,.12506);
            gl.uniform1f(location('uDistance'),4.149);
            gl.uniform2f(location('uSunAngles'),93.6*Math.PI/180,11.6*Math.PI/180);
            gl.uniform4f(location('uEarthLighting'),.038,6.569,.058,.036);
            gl.uniform2f(location('uEarthTone'),.89,3.309);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const band = new Uint8Array(7*4);
            gl.readPixels(220,190,1,7,gl.RGBA,gl.UNSIGNED_BYTE,band);
            if (band[4] < 15 || band[4] < band[6]+10 || band[20] < band[4]+20)
                throw Error('Gaia sunrise lost its warm falloff inside the horizon: ' + band);
            // Crop shot 6a at the Pixel's native density, then pan its polar sky by one pixel.
            const crop = 240, screenWidth = 2992, screenHeight = 1344;
            gl.viewport((crop-screenWidth)/2, (crop-screenHeight)/2, screenWidth, screenHeight);
            const field = Math.tan(43.687*Math.PI/360);
            gl.uniform3f(location('uProjection'), field*screenWidth/screenHeight, field, field*screenWidth/screenHeight);
            gl.uniform3f(location('uEyeDirection'), .006,.868,.496);
            gl.uniform1f(location('uDistance'), 2.304);
            gl.uniform3f(location('uCameraUp'), .98,.092,-.177);
            gl.uniform2f(location('uGain'), 1,0);
            const starFrames = [];
            for (let step = 0; step <= 8; step++) {
                const shift = step/8 * 2*field/screenHeight;
                gl.uniform3f(location('uForward'), .108+.168*shift, -.99+.102*shift, .085+.981*shift);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const samples = new Uint8Array(crop*crop*4);
                gl.readPixels(0,0,crop,crop,gl.RGBA,gl.UNSIGNED_BYTE,samples);
                starFrames.push(samples);
            }
            let checkedStars = 0, brightStarPixels = 0;
            for (let y=4; y<crop-4; y++) for (let x=4; x<crop-4; x++) {
                const i = (y*crop+x)*4;
                if (starFrames[0][i] < 10) continue;
                if (starFrames[0][i+1] >= 25) brightStarPixels++;
                const energies = starFrames.map(frame => {
                    let light = 0;
                    for (let v=-3; v<=3; v++) for (let u=-3; u<=3; u++)
                        light += frame[i+4*(v*crop+u)];
                    return light;
                });
                if (Math.min(...energies) < .65*Math.max(...energies)) throw Error('Gaia star blinked during pan');
                checkedStars++;
            }
            if (checkedStars < 10 || brightStarPixels < 20) throw Error('Gaia polar stars became too faint');
            // Look away from Earth so its changing silhouette cannot mask the star camera.
            gl.uniform3f(location('uEyeDirection'),0,0,1);
            gl.uniform3f(location('uForward'),0,0,1);
            gl.uniform3f(location('uCameraUp'),0,1,0);
            function skyPixels(degrees) {
                const field = Math.tan(degrees*Math.PI/360), width = field*screenWidth/screenHeight;
                gl.uniform3f(location('uProjection'),width,field,width);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const pixels = new Uint8Array(crop*crop*4);
                gl.readPixels(0,0,crop,crop,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
                return pixels;
            }
            const wideSky = skyPixels(42.5), zoomedSky = skyPixels(9);
            if (!wideSky.some((v,i) => i%4 !== 3 && v > 20) ||
                wideSky.some((v,i) => Math.abs(v-zoomedSky[i]) > 1))
                throw Error('Zooming Earth changed the star camera');
            gl.uniform3f(location('uStarLight'),0,1.7503,.756); // 5b extinguishes the star field.
            if (skyPixels(42.5).some((v,i) => i%4 !== 3 && v !== 0))
                throw Error('Stars remained visible with zero sky brightness');
            // With Earth enabled, both RGB and the solar-share channel feeding
            // the glare chain must be independent of the star catalogue.
            gl.activeTexture(gl.TEXTURE4);
            target(crop,crop,gl.RGBA16F);
            gl.uniform2f(location('uGain'),1,1);
            const glareSources = [0,.000194].map(brightness => {
                gl.uniform3f(location('uStarLight'),brightness,2.1493,.217);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Float32Array(crop*crop*4);
                gl.readPixels(0,0,crop,crop,gl.RGBA,gl.FLOAT,rgba);
                return rgba;
            });
            if (glareSources[0].some((v,i) => v !== glareSources[1][i]))
                throw Error('Gaia stars entered the glare source');

            // Composite the same sky over a coloured scene and neutral glare.
            // The unoccluded result is max(scene + glare, stars) per channel.
            const composeSky = program(shaders[2],shaders[16]);
            const skyField = Math.tan(42.5*radians/2), skyWidth = skyField*screenWidth/screenHeight;
            gl.uniform3f(composeSky('uProjection'),skyWidth,skyField,skyWidth);
            gl.uniform3f(composeSky('uForward'),0,0,1);
            gl.uniform3f(composeSky('uCameraUp'),0,1,0);
            gl.uniform1f(composeSky('uDistance'),2.304);
            gl.uniform3f(composeSky('uStarLight'),.000194,2.1493,.217);
            gl.uniform1f(composeSky('uStarGain'),1);
            gl.uniform1f(composeSky('uWhite'),1);
            gl.uniform1i(composeSky('uClouds'),1);
            gl.uniform1i(composeSky('uScene'),4);
            gl.uniform1i(composeSky('uGlare'),5);
            paint(target(),[1,32,8,0]);
            gl.activeTexture(gl.TEXTURE5);
            paint(target(),[6,6,6,0]);
            gl.activeTexture(gl.TEXTURE6);
            target(crop,crop);
            // The third pose puts the tangent through the centre of the crop.
            // Exclude the narrow atmosphere when comparing against unobstructed sky.
            for (const [x,z] of [[0,1],[0,-1],[1,-Math.sqrt(2.304**2-1)]]) {
                gl.uniform3f(composeSky('uEyeDirection'),x,0,z);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const result = new Uint8Array(crop*crop*4);
                gl.readPixels(0,0,crop,crop,gl.RGBA,gl.UNSIGNED_BYTE,result);
                const floor = [7,38,14,0];
                for (let i=0; i<result.length; i++) {
                    const offset = (i>>2)%crop-crop/2;
                    if (x && Math.abs(offset)<32) continue;
                    const visible = z>0 || (x && offset<0);
                    const expected = Math.max(floor[i%4],visible && i%4!==3 ? wideSky[i] : 0);
                    if (Math.abs(result[i]-expected)>1)
                        throw Error('Gaia post-glare stars lost channel maximum or Earth occlusion at '+[x,z,i]);
                }
            }
            gl.activeTexture(gl.TEXTURE0);
            // Sample the ground's illumination directly so clouds and exposure cannot hide a dip at dawn.
            program(shaders[2], shaders[3].replace('void main()', 'void renderScene()') + `
                void main() {
                    float mu = (gl_FragCoord.x - 56.5) / 4096.;
                    outColor = vec4(groundIrradiance(mu), 1.);
                }`);
            target(192,1,gl.RGBA16F);
            gl.viewport(0,0,192,1);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const dawnSamples = new Float32Array(192*4);
            gl.readPixels(0,0,192,1,gl.RGBA,gl.FLOAT,dawnSamples);
            for (let x=1; x<192; x++) for (let c=0; c<3; c++) {
                if (dawnSamples[4*x+c] < dawnSamples[4*(x-1)+c])
                    throw Error('Gaia ground darkened during sunrise at sample '+x+' channel '+c);
            }
            // Native FP16 RGB texels at the indicated solar zenith cosines.
            for (const [mu,r,g,b] of [[-5/1024,0,0,.01409], [1/1024,.01747,.03186,.03687],
                                      [13/1024,.18945,.11377,.09711]]) {
                const offset = (56 + 4096*mu)*4;
                if ([r,g,b].some((value,c) => Math.abs(dawnSamples[offset+c]-value) > .007))
                    throw Error('Gaia sunrise diverged from the captured irradiance at '+mu);
            }
            // Read the center star ray and Earth-space eye from the production camera.
            const cameraProbe = program(shaders[2], `#version 300 es
                precision highp float;
                in vec3 vEye, vStarRay;
                out vec4 result;
                void main() { result = vec4(vEye, vStarRay.x); }`);
            target(1,1,gl.RGBA32F);
            gl.viewport(0,0,1,1);
            gl.uniform3f(cameraProbe('uCameraUp'),0,1,0);
            gl.uniform3f(cameraProbe('uForward'),0,0,-1);
            function probeEye(x,z) {
                gl.uniform3f(cameraProbe('uEyeDirection'),x,0,z);
                gl.uniform1f(cameraProbe('uDistance'),Math.hypot(x,z));
                gl.drawArrays(gl.TRIANGLES,0,3);
                const sample = new Float32Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,sample);
                return sample;
            }
            const starField = Math.tan(42.5*Math.PI/360);
            for (const aspect of [.70,1,4/3]) {
                const width = aspect*tangent, limit = 16/9*tangent;
                gl.uniform3f(cameraProbe('uProjection'),width,tangent,limit);
                const pan = x => probeEye(-x,1)[3] * tangent/starField;
                for (const sign of [-1,1]) {
                    if (Math.abs(pan(sign*.65)-sign*(limit-width)) > .00001)
                        throw Error('Gaia 0b lost the original frame edge at '+aspect);
                    for (const edge of [sign*width,sign*limit]) {
                        if (Math.abs(pan(edge-.001)-2*pan(edge)+pan(edge+.001)) > .0001)
                            throw Error('Gaia star field changed speed abruptly at '+edge);
                    }
                }
            }
            // In shot 9 the center ray crosses the tangent while the globe remains visible.
            gl.uniform1i(cameraProbe('uFollowSun'),1);
            const [inside,edge,outside] = [.9998,1,1.0002].map(x => probeEye(x,3)[2]);
            if (Math.abs(inside-2*edge+outside) > .001 || inside <= outside)
                throw Error('Gaia follow camera jumped or stopped at the horizon');
            // Use one offscreen texture repeatedly, as WaveRenderer does for interrupted crossfades.
            const blend = program(shaders[0], shaders[4]);
            gl.activeTexture(gl.TEXTURE0);
            gl.uniform1i(blend('scene'),0);
            function target(w = 1, h = 1, format = gl.RGBA8) {
                const texture = gl.createTexture(), framebuffer = gl.createFramebuffer();
                gl.bindTexture(gl.TEXTURE_2D,texture);
                gl.texStorage2D(gl.TEXTURE_2D,1,format,w,h);
                gl.bindFramebuffer(gl.FRAMEBUFFER,framebuffer);
                gl.framebufferTexture2D(gl.FRAMEBUFFER,gl.COLOR_ATTACHMENT0,gl.TEXTURE_2D,texture,0);
                return {texture,framebuffer};
            }
            const screen = target(), offscreen = target();
            gl.viewport(0,0,1,1);
            gl.disable(gl.DITHER);
            const colors = [[230,31,66,191],[35,187,79,63],[17,43,210,139]];
            function paint(dest, color) {
                gl.bindFramebuffer(gl.FRAMEBUFFER,dest.framebuffer);
                gl.clearColor(...color.map(c=>c/255));
                gl.clear(gl.COLOR_BUFFER_BIT);
            }
            function overlay(color, opacity) {
                if (opacity === 1) return paint(screen,color);
                paint(offscreen,color);
                gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
                gl.bindTexture(gl.TEXTURE_2D,offscreen.texture);
                gl.enable(gl.BLEND);
                gl.blendColor(opacity,opacity,opacity,opacity);
                gl.blendEquation(gl.FUNC_ADD);
                gl.blendFuncSeparate(gl.CONSTANT_COLOR,gl.ONE_MINUS_CONSTANT_COLOR,gl.ZERO,gl.ONE);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.disable(gl.BLEND);
            }
            for (const weights of [[1,0,0],[0,1,0],[0,0,1],[.7,.3,0],[0,.4,.6],[.3,.2,.5],[.28,.5,.22]]) {
                const [waves,canyon,gaia] = weights;
                if (waves > 0) paint(screen,colors[0]);
                if (canyon > 0) overlay(colors[1],canyon/(waves+canyon));
                if (gaia > 0) overlay(colors[2],waves+canyon === 0 ? 1 : gaia);
                const rgba = new Uint8Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
                for (let c=0; c<4; c++) {
                    const expected = c === 3 ? colors[weights.findIndex(w=>w>0)][c]
                            : weights.reduce((sum,w,i)=>sum+w*colors[i][c],0);
                    if (Math.abs(rgba[c]-expected)>1.5) throw Error('Blend '+weights+' returned '+rgba);
                }
            }
            // At one terrain point, turning towards or away from the surface changes the
            // reflection. Moving farther away changes only the fog and focus at the same angle.
            program(shaders[5], shaders[6]);
            const surface = program(`#version 300 es
                uniform float testHeight, testDepth, testDetailSpan, testSideSlope, testAcross;
                uniform vec3 testNormal, eye;
                uniform vec2 fogDepth, focus;
                out vec3 world, normal;
                out vec4 viewAndVisibility;
                out float across;
                out float blur;
                void main() {
                    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                    gl_Position = vec4(p * 2. - 1., 0., 1.);
                    world = vec3(-.5 + testAcross, testHeight, testDepth);
                    across = testAcross / 127.;
                    normal = vec3(testNormal.x, testNormal.y + p.x * testNormal.z, testSideSlope);
                    vec3 delta = eye - world;
                    float d = length(delta);
                    viewAndVisibility = vec4(delta/max(.001,d), 1.-clamp((d-fogDepth.x)/(fogDepth.y-fogDepth.x),0.,1.));
                    blur = clamp(abs(d-focus.x)/max(1.,abs(focus.y)),0.,1.);
                    world.z += p.x * testDetailSpan;
                }`, shaders[6]);
            gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
            const testPalette = gl.createTexture();
            gl.bindTexture(gl.TEXTURE_2D,testPalette);
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,2,1,0,gl.RGBA,gl.UNSIGNED_BYTE,
                    new Uint8Array([255,0,0,255,0,0,255,255]));
            for (const name of [gl.TEXTURE_MIN_FILTER,gl.TEXTURE_MAG_FILTER])
                gl.texParameteri(gl.TEXTURE_2D,name,gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);
            gl.uniform1f(surface('terrainGain'),1);
            gl.uniform2f(surface('fogDepth'),20,40);
            gl.uniform3f(surface('fogColour'),0,1,0);
            gl.uniform2f(surface('focus'),20,40);
            gl.uniform1f(surface('fadeColour'),1);
            gl.uniform1f(surface('testDepth'),32);
            gl.uniform3f(surface('testNormal'),0,1,0);
            for (const [dx, dy, expected] of [
                [0,20,[0,0,255,0]], [20,0,[255,0,0,0]],
                [0,30,[0,128,128,64]], [0,60,[0,255,0,255]]
            ]) {
                gl.uniform3f(surface('eye'),-.5+dx,dy,32);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Uint8Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
                if (rgba.some((value, i) => Math.abs(value-expected[i]) > 1)) {
                    throw Error('Canyon material returned '+rgba+' instead of '+expected);
                }
            }
            // Verify SDR capping and the HDR shoulder in a float target before the lens passes.
            if (!gl.getExtension('EXT_color_buffer_float')) throw Error('Canyon float readback unavailable');
            target(1,1,gl.RGBA16F);
            gl.bindTexture(gl.TEXTURE_2D,testPalette);
            gl.uniform1f(surface('testHeight'),10);
            gl.uniform3f(surface('lineShape'),32,0,0);
            gl.uniform2f(surface('detailScale'),1,2);
            gl.uniform3f(surface('lineColour'),.7,.25,0);
            gl.uniform3f(surface('fogColour'),.77,.77,.77);
            for (const hdr of [false,true]) {
                gl.uniform1i(surface('hdrHighlights'),hdr);
                for (const [distance, expected] of [
                    [20,[hdr ? 1.1867 : 1,.5,0,0]], [30,[hdr ? 1.0684 : 1,.635,0,.25]],
                    [39,[.8015,.7565,.6815,.475]], [60,[.77,.77,.77,1]]
                ]) {
                    gl.uniform3f(surface('eye'),-.5,10+distance,32);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    const rgba = new Float32Array(4);
                    gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,rgba);
                    if (rgba.some((value,i)=>Math.abs(value-expected[i])>.002))
                        throw Error('Canyon terrain colour at distance '+distance+': '+rgba+' (expected '+expected+')');
                }
            }
            checkCanyonStripe(gl, surface, testPalette);
            gl.uniform1i(surface('hdrHighlights'),false);
            gl.uniform1f(surface('skyBlur'),1);
            for (const [depth, expected] of [[126.89,1], [126.91,0]]) {
                gl.clearColor(0,0,0,0);
                gl.clear(gl.COLOR_BUFFER_BIT);
                gl.uniform1f(surface('testDepth'),depth);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Float32Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,rgba);
                if (rgba[3] !== expected) throw Error('Canyon terrain cutoff at '+depth+': '+rgba);
            }
            gl.uniform3f(surface('fogColour'),0,1,0);
            gl.uniform3f(surface('lineShape'),32,0,0);
            gl.uniform1f(surface('testHeight'),0);
            gl.uniform1f(surface('skyBlur'),.8);
            // Fog colour and focus follow the same smooth fade on either end of the grid.
            for (const [depth, expected] of [
                [122.9,0], [124.9,0], [125.4,.15625], [125.9,.5], [126.4,.84375], [126.89,1],
                [4,0], [3,.15625], [2,.5], [1,.84375], [0,1]
            ]) {
                gl.uniform1f(surface('testDepth'),depth);
                gl.uniform3f(surface('eye'),-.5,20,depth);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Float32Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,rgba);
                if (Math.abs(rgba[1]-expected)>.002 || Math.abs(rgba[3]-.8*expected)>.002)
                    throw Error('Canyon mesh edge did not blend into the sky at '+depth+': '+rgba);
            }
            gl.uniform1f(surface('testDepth'),32);
            for (const [side, expected] of [[-.5,.8],[-.475,.4],[-.45,0],[.45,0],[.475,.4],[.5,.8]]) {
                gl.uniform1f(surface('testAcross'),127*side);
                gl.uniform3f(surface('eye'),-.5+127*side,20,32);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Float32Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,rgba);
                if (Math.abs(rgba[3]-expected)>.002)
                    throw Error('Canyon focus changed abruptly at the side of the terrain: '+side+' / '+rgba);
            }
            gl.uniform1f(surface('testAcross'),0);
            // Sweep a grazing reflection half a pixel and compare it with a steady bright ridge.
            target(4,2);
            gl.viewport(0,0,4,2);
            gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
            // Same test ramp, plus Volvic 02's red curve and Bir B04's blue curve.
            const grazingPalette = new Float32Array(512*4);
            for (let i=0; i<512; i++) {
                const g = (1-i/511)**4;
                grazingPalette[4*i] = Math.max(0,1-8*Math.max(.5/64,1-g));
                grazingPalette[4*i+1] = (.8*g**.280002+.494864)*.77;
                grazingPalette[4*i+2] = .6*g**.09+.546;
            }
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA16F,512,1,0,gl.RGBA,gl.FLOAT,grazingPalette);
            gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
            gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);
            gl.uniform1f(surface('testDepth'),32);
            gl.uniform1f(surface('testHeight'),0);
            gl.uniform3f(surface('eye'),-.5,20,32);
            const grazing = new Uint8Array(4);
            const incidence = 1023/1024;
            gl.uniform3f(surface('testNormal'),Math.sqrt(1-incidence**2),incidence,0);
            gl.drawArrays(gl.TRIANGLES,0,3);
            gl.readPixels(1,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,grazing);
            if (Math.abs(grazing[1]-120)>1 || Math.abs(grazing[2]-221)>1)
                throw Error('Canyon near-normal palette lost colour: '+grazing);
            const [steady, centred, shifted] = [[0,0],[-.09375,.25],[-.0625,.25]].map(([bias,slope]) => {
                gl.uniform3f(surface('testNormal'),1,bias,slope);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(1,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,grazing);
                return grazing[0];
            });
            if (Math.abs(steady-239)>2 || Math.abs(centred-223)>3 || Math.abs(shifted-191)>3)
                throw Error('Canyon grazing ridge brightness: '+[steady,centred,shifted]);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
            gl.uniform1i(surface('surfaceDetail'),1);
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RG8,1,1,0,gl.RG,gl.UNSIGNED_BYTE,new Uint8Array([145,128]));
            gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
            gl.uniform1f(surface('bump'),.6);
            gl.uniform3f(surface('testNormal'),.01,.13,0);
            gl.uniform3f(surface('eye'),19.5,0,32);
            const steep = [.9,.93].map(slope => {
                gl.uniform1f(surface('testSideSlope'),slope);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(1,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,grazing);
                return grazing[0];
            });
            if (Math.abs(steep[0]-steep[1])>6) throw Error('Canyon ripple flipped on a steep slope: '+steep);
            gl.uniform1f(surface('testSideSlope'),0);
            gl.uniform3f(surface('eye'),-.5,20,32);
            // Pan a fine material ripple across a grazing highlight at two pixel footprints.
            const ripple = new Uint8Array(128*128*2);
            for (let i=0; i<128*128; i++) {
                ripple[2*i] = Math.round(127.5+9*Math.sin(2*Math.PI*25*Math.floor(i/128)/128));
                ripple[2*i+1] = 128;
            }
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RG8,128,128,0,gl.RG,gl.UNSIGNED_BYTE,ripple);
            gl.generateMipmap(gl.TEXTURE_2D);
            gl.uniform1f(surface('bump'),1);
            gl.uniform2f(surface('detailScale'),1,0);
            gl.uniform3f(surface('testNormal'),1,.06,0);
            function pan(footprint, filter) {
                gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,filter);
                gl.uniform1f(surface('testDetailSpan'),4*footprint);
                return Array.from({length:16}, (_, frame) => {
                    gl.uniform1f(surface('detailTravel'),frame/(16*25));
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    gl.readPixels(1,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,grazing);
                    return grazing[0];
                });
            }
            const stockNear = pan(1.5,gl.LINEAR);
            const near = pan(1.5,gl.LINEAR_MIPMAP_LINEAR), far = pan(8,gl.LINEAR_MIPMAP_LINEAR);
            const amplitude = values => Math.max(...values)-Math.min(...values);
            if (amplitude(near)<40 || near.some((v,i)=>Math.abs(v-stockNear[i])>2) || amplitude(far)>amplitude(near)*.3)
                throw Error('Canyon material lost nearby detail or flickered at distance: '+[amplitude(stockNear),amplitude(near),amplitude(far)]);
            gl.activeTexture(gl.TEXTURE0);
            gl.viewport(0,0,1,1);
            const post = program(shaders[0], shaders[7]), previous = target(), clearFocus = target();
            const postProgram = gl.getParameter(gl.CURRENT_PROGRAM);
            paint(clearFocus,[0,255,0,255]);
            gl.activeTexture(gl.TEXTURE2);
            gl.bindTexture(gl.TEXTURE_2D,clearFocus.texture);
            gl.uniform1i(post('focusMask'),2);
            function bindCones(textures) {
                textures.forEach((texture, i) => {
                    gl.activeTexture(gl.TEXTURE3+i);
                    gl.bindTexture(gl.TEXTURE_2D,texture);
                    gl.uniform1i(post('cone'+i),3+i);
                });
                gl.activeTexture(gl.TEXTURE0);
            }
            bindCones(Array(4).fill(clearFocus.texture));
            paint(offscreen,[0,255,0,255]);
            paint(previous,[255,0,0,255]);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,previous.texture);
            gl.activeTexture(gl.TEXTURE0);
            gl.bindTexture(gl.TEXTURE_2D,offscreen.texture);
            gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
            gl.uniform1i(post('previousFrame'),1);
            gl.uniform1f(post('presetMinScale'),1);
            const feedbackScale = (x, y) => gl.uniformMatrix2fv(post('feedbackTransform'),false,[x,0,0,y]);
            feedbackScale(1,1);
            for (const samples of [1,4,12]) for (const retention of [0,.4,.8]) {
                gl.uniform1i(post('focusSamples'),samples);
                gl.uniform1f(post('retention'),retention);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Uint8Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
                if (Math.abs(rgba[0]-255*retention)>1 || Math.abs(rgba[1]-255*(1-retention))>1 || rgba[3]!==255)
                    throw Error('Canyon feedback '+retention+' with '+samples+' focus samples returned '+rgba);
            }
            // A centre highlight must contribute only the preset's history weight even on a sharp ridge.
            paint(offscreen,[0,255,0,0]);
            gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
            for (const softness of [0,.1,.8]) for (const retention of [.06,.09,.84]) {
                gl.uniform1f(post('softness'),softness);
                gl.uniform1f(post('retention'),retention);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba=new Uint8Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
                if (Math.abs(rgba[0]-255*retention)>1) throw Error('Canyon amplified a reflecting ridge: '+rgba);
            }
            // Volcano can reveal a bright ridge where the preceding frame was still dark sky.
            gl.uniform1f(post('retention'),.84);
            for (const samples of [1,4,12]) for (const softness of [.1,.45]) {
                gl.uniform1i(post('focusSamples'),samples);
                gl.uniform1f(post('softness'),softness);
                for (const [oldGreen,expected] of [[0,212],[40,211],[180,192]]) {
                    paint(previous,[0,oldGreen,0,255]);
                    gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    const rgba=new Uint8Array(4);
                    gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
                    if (Math.abs(rgba[1]-expected)>4)
                        throw Error('Canyon dark sky echo or missing terrain trail: '+samples+' / '+softness+' / '+rgba);
                }
            }
            paint(previous,[255,0,0,255]);
            // Voyage 04 magnifies a narrow piece of the horizon. A reflection that moves off a
            // pixel can leave a short trail there, but it must not flash across the empty sky.
            const flareHistory = target(64,32), flareScreen = target(64,32), flareTerrain = target(64,32);
            const skyRed = 16;
            paint(flareHistory,[skyRed,0,0,255]);
            paint(flareTerrain,[skyRed,0,0,255]);
            gl.enable(gl.SCISSOR_TEST);
            gl.scissor(29,14,6,4);
            paint(flareHistory,[255,255,255,255]);
            gl.scissor(39,21,3,3);
            paint(flareHistory,[255,255,255,255]);
            gl.scissor(5,21,5,5);
            paint(flareHistory,[255,255,255,255]);
            gl.scissor(21,7,7,5);
            paint(flareTerrain,[skyRed,80,0,255]);
            gl.scissor(31,15,4,4);
            paint(flareTerrain,[skyRed,80,0,255]);
            gl.disable(gl.SCISSOR_TEST);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,flareHistory.texture);
            gl.activeTexture(gl.TEXTURE0);
            gl.bindTexture(gl.TEXTURE_2D,flareTerrain.texture);
            gl.bindFramebuffer(gl.FRAMEBUFFER,flareScreen.framebuffer);
            gl.viewport(0,0,64,32);
            gl.uniform1i(post('focusSamples'),1);
            gl.uniform1i(post('nativeResolution'),true);
            gl.uniform1f(post('presetMinScale'),.01);
            gl.uniform3f(post('skyColour'),(skyRed+.3)/255,0,0);
            const sky = new Uint8Array(4), reflection = new Uint8Array(4), terrainTrail = new Uint8Array(4);
            for (const frames of [.5,1,2]) {
                const weight = .09 ** frames;
                gl.uniform1f(post('retention'),weight);
                feedbackScale(.06 ** frames,.01 ** frames);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(42,23,1,1,gl.RGBA,gl.UNSIGNED_BYTE,sky);
                gl.readPixels(32,16,1,1,gl.RGBA,gl.UNSIGNED_BYTE,reflection);
                gl.readPixels(24,9,1,1,gl.RGBA,gl.UNSIGNED_BYTE,terrainTrail);
                if (sky[0] !== skyRed || Math.abs(reflection[0]-skyRed-(255-skyRed)*weight)>1)
                    throw Error('Magnified Canyon feedback leaked into the sky or lost its local trail');
                if (terrainTrail[0]-skyRed>2 || (frames<=1 && terrainTrail[0]===skyRed))
                    throw Error('Canyon terrain received an incorrect stretched trail: '+terrainTrail[0]);
            }
            // A mild warp and an uncovered previous-frame ridge must both leave clear sky alone.
            gl.uniform1f(post('retention'),.4);
            for (const [width,height] of [[64,32],[32,16]]) {
                const factor = width / 64;
                gl.uniform1i(post('nativeResolution'),factor===1);
                gl.viewport(0,0,width,height);
                for (const [scale,x] of [[.8,42],[1,7]]) {
                    gl.uniform1f(post('presetMinScale'),scale);
                    feedbackScale(scale,scale);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    gl.readPixels(Math.floor(x*factor),Math.floor(23*factor),1,1,gl.RGBA,gl.UNSIGNED_BYTE,sky);
                    gl.readPixels(32*factor,16*factor,1,1,gl.RGBA,gl.UNSIGNED_BYTE,reflection);
                    if (sky[0]!==skyRed || sky[1]!==0 || sky[2]!==0 || sky[3]!==255)
                        throw Error('Canyon history showed through clear sky at scale '+scale+' and width '+width+': '+sky);
                    if (Math.abs(reflection[0]-skyRed-(255-skyRed)*.4)>1)
                        throw Error('Canyon discarded a local terrain trail: '+reflection);
                }
            }
            gl.uniform1f(post('presetMinScale'),1);
            gl.uniform1i(post('nativeResolution'),false);
            feedbackScale(1,1);
            gl.uniform1f(post('softness'),0);
            // The same colour bounds hold through focus and feedback at reduced render resolution.
            if (!gl.getExtension('EXT_color_buffer_float')) throw Error('Canyon HDR check requires float colour targets');
            function floatTarget(size, color) {
                const texture=gl.createTexture(), framebuffer=gl.createFramebuffer();
                gl.bindTexture(gl.TEXTURE_2D,texture);
                gl.texStorage2D(gl.TEXTURE_2D,1,gl.RGBA16F,size,size);
                gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
                gl.bindFramebuffer(gl.FRAMEBUFFER,framebuffer);
                gl.framebufferTexture2D(gl.FRAMEBUFFER,gl.COLOR_ATTACHMENT0,gl.TEXTURE_2D,texture,0);
                if (gl.checkFramebufferStatus(gl.FRAMEBUFFER)!==gl.FRAMEBUFFER_COMPLETE) throw Error('Missing FP16 target');
                gl.clearBufferfv(gl.COLOR,0,color);
                return {texture,framebuffer};
            }
            const ridge=floatTarget(2,[1,.25,.5,1]), trail=floatTarget(2,[.5,.75,1,1]);
            const small=floatTarget(2,[0,0,0,0]), scaled=floatTarget(4,[0,0,0,0]);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,trail.texture);
            gl.activeTexture(gl.TEXTURE0);
            gl.bindTexture(gl.TEXTURE_2D,ridge.texture);
            for (const trails of [false,true]) {
                const size=trails ? 2 : 4;
                gl.bindFramebuffer(gl.FRAMEBUFFER,trails ? small.framebuffer : scaled.framebuffer);
                gl.viewport(0,0,size,size);
                gl.uniform1f(post('retention'),trails ? .5 : 0);
                gl.drawArrays(gl.TRIANGLES,0,3);
                if (trails) {
                    gl.bindFramebuffer(gl.FRAMEBUFFER,scaled.framebuffer);
                    gl.bindTexture(gl.TEXTURE_2D,small.texture);
                    gl.viewport(0,0,4,4);
                    program(shaders[0],shaders[4]);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    gl.useProgram(postProgram);
                }
                const color=trails ? [.75,.5,.75,1] : [1,.25,.5,1];
                const pixels=new Float32Array(4*4*4);
                gl.readPixels(0,0,4,4,gl.RGBA,gl.FLOAT,pixels);
                if (pixels.some((v,i)=>Math.abs(v-color[i%4])>.002)) throw Error('Canyon HDR finish: '+pixels);
            }
            // Defocus should cover the same fraction of the picture at both rendering sizes.
            program(shaders[0],shaders[9]);
            const downsample = gl.getParameter(gl.CURRENT_PROGRAM);
            program(shaders[0],shaders[4]);
            const boxFilter = gl.getParameter(gl.CURRENT_PROGRAM);
            const downsampled = new Map();
            function filterLevels(texture,size,levels,filter=downsample) {
                gl.useProgram(filter);
                let source = texture;
                for (let level=1;level<=levels;level++) {
                    const width = size >> level;
                    if (!downsampled.has(width)) downsampled.set(width,floatTarget(width,[0,0,0,0]));
                    const destination = downsampled.get(width);
                    gl.bindFramebuffer(gl.FRAMEBUFFER,destination.framebuffer);
                    gl.bindTexture(gl.TEXTURE_2D,source);
                    gl.viewport(0,0,width,width);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                    source = destination.texture;
                }
                gl.bindTexture(gl.TEXTURE_2D,texture);
                gl.bindFramebuffer(gl.FRAMEBUFFER,null);
                gl.useProgram(postProgram);
            }
            gl.useProgram(postProgram);
            gl.uniform1f(post('retention'),0);
            const coneTargets = new Map();
            function conesAt(size) {
                if (!coneTargets.has(size)) {
                    coneTargets.set(size,Array.from({length: 4}, () => floatTarget(size,[0,0,0,1])));
                }
                return coneTargets.get(size);
            }
            const coneFilter = program(shaders[0],shaders[13]);
            const coneProgram = gl.getParameter(gl.CURRENT_PROGRAM);
            function filterCones(texture,size,samples,limit=samples===12 ? 640 : 512,lensHeight=256) {
                const coneSize = Math.min(size,limit), cones = conesAt(coneSize);
                const level = Math.floor(Math.log2(4*size/(3*coneSize)));
                const seed = level ? downsampled.get(size >> level).texture : texture;
                gl.useProgram(coneProgram);
                gl.viewport(0,0,coneSize,coneSize);
                const stockTexel = .70/Math.min(size,lensHeight);
                gl.uniform2f(coneFilter('stockTexel'),stockTexel,stockTexel);
                cones.forEach(({framebuffer},i) => {
                    gl.bindFramebuffer(gl.FRAMEBUFFER,framebuffer);
                    gl.bindTexture(gl.TEXTURE_2D,i ? cones[i-1].texture : seed);
                    const radius=Math.sqrt(2/.75)*.5*2**i, angle=(i%2)*Math.PI/8;
                    gl.uniform2f(coneFilter('ringAxis'),radius*Math.cos(angle),radius*Math.sin(angle));
                    gl.drawArrays(gl.TRIANGLES,0,3);
                });
                gl.useProgram(postProgram);
                bindCones(cones.map(cone=>cone.texture));
                gl.bindTexture(gl.TEXTURE_2D,texture);
            }
            // A reduction with an odd source size must preserve each of three neighbouring lines.
            {
                const odd = floatTarget(221,[0,0,0,0]), lines = new Float32Array(221*3*4);
                for (let i=0;i<221*3;i++) lines[4*i+Math.floor(i/221)] = 1;
                gl.texSubImage2D(gl.TEXTURE_2D,0,0,109,221,3,gl.RGBA,gl.FLOAT,lines);
                filterLevels(odd.texture,221,1);
                gl.bindFramebuffer(gl.FRAMEBUFFER,downsampled.get(110).framebuffer);
                const column = new Float32Array(110*4);
                gl.readPixels(55,0,1,110,gl.RGBA,gl.FLOAT,column);
                for (let c=0;c<3;c++) {
                    const energy = column.filter((_,i)=>i%4===c).reduce((a,b)=>a+b,0) * 221 / 110;
                    if (Math.abs(energy-1)>.03) throw Error('Canyon odd mip pulses at row '+(109+c)+': '+energy);
                }
                gl.bindFramebuffer(gl.FRAMEBUFFER,null);
                gl.deleteFramebuffer(odd.framebuffer);
                gl.deleteTexture(odd.texture);
            }
            // A vertical slice of a 1280×540 frame. Move a horizontal reflection by
            // one row in each channel, using only the first cone as in Voyage.
            const sweep = floatTarget(540,[0,0,0,1]), bands = new Float32Array(540*3*4);
            for (let i=0; i<540*3; i++) bands[4*i+Math.floor(i/540)] = 1;
            gl.texSubImage2D(gl.TEXTURE_2D,0,0,276,540,3,gl.RGBA,gl.FLOAT,bands);
            filterLevels(sweep.texture,540,1);
            filterCones(sweep.texture,540,4,288,144);
            floatTarget(540,[0,0,0,1]);
            gl.bindTexture(gl.TEXTURE_2D,sweep.texture);
            gl.viewport(0,0,540,540);
            gl.uniform1i(post('focusSamples'),4);
            gl.uniform1f(post('softness'),.34);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const column = new Float32Array(32*4);
            gl.readPixels(270,260,1,32,gl.RGBA,gl.FLOAT,column);
            for (let c=0; c<3; c++) {
                const light = column.filter((_,i)=>i%4===c);
                const energy = light.reduce((a,b)=>a+b,0);
                if (Math.abs(energy-1)>.08 || light.some((v,i)=>Math.abs(v-column[4*Math.max(0,i-c)])>.04))
                    throw Error('Canyon first cone pulsed at half resolution: '+energy);
            }
            // With solid test layers the final shader must interpolate adjacent cones and blend sharp detail.
            const cones = conesAt(256);
            cones.forEach((cone,i)=>paint(cone,[51*(i+1),0,0,255]));
            paint(offscreen,[0,0,0,255]);
            gl.useProgram(postProgram);
            bindCones(cones.map(cone=>cone.texture));
            gl.bindTexture(gl.TEXTURE_2D,offscreen.texture);
            gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
            gl.viewport(0,0,1,1);
            gl.uniform1i(post('focusSamples'),4);
            for (const [softness, expected] of [[.1,15.3],[.35,51],[.6,127.5],[.75,173.4],[1,204]]) {
                gl.uniform1f(post('softness'),softness);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Uint8Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
                if (Math.abs(rgba[0]-expected)>1) throw Error('Canyon focus layer at '+softness+': '+rgba[0]);
            }
            const edgeWidths = {4: [], 12: []};
            for (const size of [256,768]) {
                const edge = gl.createTexture(), bytes = new Uint8Array(size*size*4);
                for (let i=0; i<size*size; i++) if (i%size < size/2) bytes[i*4]=255;
                gl.bindTexture(gl.TEXTURE_2D,edge);
                gl.texStorage2D(gl.TEXTURE_2D,1,gl.RGBA8,size,size);
                gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.UNSIGNED_BYTE,bytes);
                gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
                filterLevels(edge,size,4);
                for (const samples of [1,4,12]) {
                    if (samples !== 1) filterCones(edge,size,samples);
                    gl.bindFramebuffer(gl.FRAMEBUFFER,null);
                    gl.viewport(0,0,640,1);
                    for (const softness of [0,1]) {
                        gl.uniform1i(post('focusSamples'),samples);
                        gl.uniform1f(post('softness'),softness);
                        gl.drawArrays(gl.TRIANGLES,0,3);
                        const row = new Uint8Array(640*4);
                        gl.readPixels(0,0,640,1,gl.RGBA,gl.UNSIGNED_BYTE,row);
                        let width = 0;
                        for (let x=280; x<360; x++) if (row[x*4]>25 && row[x*4]<230) width++;
                        if (softness && samples !== 1) edgeWidths[samples].push(width);
                        else if (width>3) throw Error('Canyon blurred a sharp edge with '+samples+' samples and softness '+softness);
                    }
                }
                gl.deleteTexture(edge);
            }
            for (const widths of Object.values(edgeWidths)) {
                if (Math.min(...widths)<8 || Math.abs(widths[0]-widths[1])>4) {
                    throw Error('Canyon focus changed with render resolution: '+widths);
                }
            }
            if (edgeWidths[4].some((w,i)=>Math.abs(w-edgeWidths[12][i])>2)) {
                throw Error('Canyon blur radius changed between focus settings: '+JSON.stringify(edgeWidths));
            }
            // The same small highlight at different positions in the mip grid should retain its shape.
            const size=1024, centre=size/2, lights=new Uint8Array(size*size*4);
            gl.uniform1i(post('nativeResolution'),true);
            const offsets=[[0,0],[3,3],[7,5]];
            offsets.forEach(([dx,dy],channel)=>{
                for (let y=0;y<4;y++) for (let x=0;x<4;x++) {
                    lights[((centre+dy+y)*size+centre+dx+x)*4+channel]=255;
                }
            });
            const lightTexture=gl.createTexture(), lightResult=floatTarget(size,[0,0,0,1]);
            gl.bindTexture(gl.TEXTURE_2D,lightTexture);
            gl.texStorage2D(gl.TEXTURE_2D,1,gl.RGBA16F,size,size);
            gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.FLOAT,
                    Float32Array.from(lights, value=>value/255));
            gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
            filterLevels(lightTexture,size,4,boxFilter);
            function phaseError(samples) {
                filterCones(lightTexture,size,samples);
                gl.bindFramebuffer(gl.FRAMEBUFFER,lightResult.framebuffer);
                gl.viewport(0,0,size,size);
                gl.uniform1i(post('focusSamples'),samples);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const patchSize = 116, area = 100;
                const patch=new Float32Array(patchSize*patchSize*4);
                gl.readPixels(centre-50,centre-50,patchSize,patchSize,gl.RGBA,gl.FLOAT,patch);
                let error=0, energy=0, peak=0;
                for (let y=4;y<4+area;y++) for (let x=4;x<4+area;x++) {
                    const red=patch[(y*patchSize+x)*4];
                    energy+=red;
                    for (const channel of [1,2]) {
                        const [dx,dy]=offsets[channel];
                        const shifted=patch[((y+dy)*patchSize+x+dx)*4+channel];
                        const change = Math.abs(shifted-red);
                        error+=change**2;
                        peak=Math.max(peak,change);
                    }
                }
                if (Math.abs(energy-16)>16*.08) throw Error('Canyon lost a bright reflection: '+energy);
                // Equal-radius samples around the highlight should decay together.
                const redAt = (x,y) => patch[(y*patchSize+x)*4];
                const lightAt = (x,y) => {
                    const ix=Math.floor(x), iy=Math.floor(y), fx=x-ix, fy=y-iy;
                    return (1-fy)*((1-fx)*redAt(ix,iy)+fx*redAt(ix+1,iy))
                         + fy*((1-fx)*redAt(ix,iy+1)+fx*redAt(ix+1,iy+1));
                };
                let spread=0;
                for (const radius of [10,14,18,22,26,30]) {
                    const ring = Array.from({length: 16}, (_,i) => {
                        const angle = i*Math.PI/8;
                        return lightAt(51.5+radius*Math.cos(angle),51.5+radius*Math.sin(angle));
                    });
                    spread = Math.max(spread, Math.max(...ring)-Math.min(...ring));
                }
                const angularError = spread/lightAt(51.5,51.5);
                if (angularError > .12) throw Error('Canyon highlight formed a square halo: '+angularError);
                return {rms:255*Math.sqrt(error/(2*area*area)), peak:255*peak};
            }
            const boxErrors=[4,12].map(phaseError);
            filterLevels(lightTexture,size,4);
            gl.viewport(0,0,size,size);
            const filteredErrors=[4,12].map(phaseError);
            if (filteredErrors.some(({rms,peak},i)=>rms>boxErrors[i].rms || peak>2))
                throw Error('Canyon moving highlight variation: '+JSON.stringify({boxErrors,filteredErrors}));
            const focusFilter = program(shaders[0],shaders[10]);
            const filterProgram = gl.getParameter(gl.CURRENT_PROGRAM);
            const maskSize = 512, maskRow = target(maskSize,maskSize,gl.RG8),
                    mask = target(maskSize,maskSize,gl.RG8), focusResult = target(size,size);
            const floatRow = target(maskSize,maskSize,gl.RGBA16F), floatMask = target(maskSize,maskSize,gl.RGBA16F);
            for (const texture of [maskRow.texture, mask.texture, floatRow.texture, floatMask.texture]) {
                gl.bindTexture(gl.TEXTURE_2D,texture);
                for (const param of [gl.TEXTURE_WRAP_S, gl.TEXTURE_WRAP_T])
                    gl.texParameteri(gl.TEXTURE_2D,param,gl.CLAMP_TO_EDGE);
                for (const param of [gl.TEXTURE_MIN_FILTER, gl.TEXTURE_MAG_FILTER])
                    gl.texParameteri(gl.TEXTURE_2D,param,gl.LINEAR);
            }
            const probe = new Uint8Array(size*size*4), blue = new Uint8Array(48);
            for (let y=0; y<size; y++) probe[(y*size+size/2)*4+2] = 255;
            function focusProbe(softness) {
                gl.useProgram(postProgram);
                gl.bindFramebuffer(gl.FRAMEBUFFER,focusResult.framebuffer);
                gl.viewport(0,0,size,size);
                gl.bindTexture(gl.TEXTURE_2D,lightTexture);
                gl.uniform1i(post('focusSamples'),12);
                gl.uniform1f(post('softness'),softness);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(size/2-6,size/2,12,1,gl.RGBA,gl.UNSIGNED_BYTE,blue);
                return blue.filter((_,i)=>i%4===2);
            }
            function filterMask(focusOnly = false, row = maskRow, result = mask) {
                gl.useProgram(filterProgram);
                gl.uniform1i(focusFilter('focusOnly'),focusOnly);
                gl.uniform1i(focusFilter('fullResolution'),2);
                gl.activeTexture(gl.TEXTURE2);
                gl.bindTexture(gl.TEXTURE_2D,lightTexture);
                gl.activeTexture(gl.TEXTURE0);
                gl.viewport(0,0,maskSize,maskSize);
                for (const [dest, source, x, y] of [
                    [row,downsampled.get(maskSize).texture,1,0], [result,row.texture,0,1]
                ]) {
                    gl.bindFramebuffer(gl.FRAMEBUFFER,dest.framebuffer);
                    gl.bindTexture(gl.TEXTURE_2D,source);
                    gl.uniform1i(focusFilter('vertical'),y);
                    gl.uniform2f(focusFilter('direction'),x/maskSize,y/maskSize);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                }
                gl.activeTexture(gl.TEXTURE2);
                gl.bindTexture(gl.TEXTURE_2D,result.texture);
                gl.activeTexture(gl.TEXTURE0);
            }
            // Half focus is exact in FP16 but between two RG8 codes. Check both passes
            // before running the moving silhouette and trail tests on the RG8 fallback.
            gl.bindFramebuffer(gl.FRAMEBUFFER,downsampled.get(maskSize).framebuffer);
            gl.clearBufferfv(gl.COLOR,0,[0,0,0,.5]);
            filterMask(true,floatRow,floatMask);
            const halfFocus = new Float32Array(4);
            gl.readPixels(maskSize/2,maskSize/2,1,1,gl.RGBA,gl.FLOAT,halfFocus);
            if (Math.abs(halfFocus[0]-.5) > .0005) throw Error('Canyon FP16 focus quantized: '+halfFocus[0]);
            function maskProbe(edge) {
                for (let y=0; y<size; y++) for (let x=0; x<size; x++)
                    probe[(y*size+x)*4+3] = x < edge ? 79 : 255;
                gl.bindTexture(gl.TEXTURE_2D,lightTexture);
                gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.FLOAT,
                        Float32Array.from(probe,value=>value/255));
                filterLevels(lightTexture,size,4);
                filterMask();
            }
            maskProbe(size/2);
            filterCones(lightTexture,size,12);
            const firstFocus = focusProbe(.155);
            // With feedback off the final colour must be identical with or without terrain coverage.
            const fullFocusFrame = new Uint8Array(size*size*4), focusOnlyFrame = new Uint8Array(fullFocusFrame.length);
            gl.readPixels(0,0,size,size,gl.RGBA,gl.UNSIGNED_BYTE,fullFocusFrame);
            filterMask(true);
            const maskLine = new Uint8Array(maskSize*4);
            gl.readPixels(0,maskSize/2,maskSize,1,gl.RGBA,gl.UNSIGNED_BYTE,maskLine);
            if (maskLine.some((value,i)=>i%4===1 && value!==0))
                throw Error('Canyon computed coverage with feedback off');
            focusProbe(.155);
            gl.readPixels(0,0,size,size,gl.RGBA,gl.UNSIGNED_BYTE,focusOnlyFrame);
            if (focusOnlyFrame.some((value,i)=>value!==fullFocusFrame[i]))
                throw Error('Canyon focus changed with feedback off');
            maskProbe(size/2+1);
            const secondFocus = focusProbe(.155);
            const focusFlash = Math.max(...firstFocus.map((value,i)=>Math.abs(value-secondFocus[i])));
            if (focusFlash > 16) throw Error('Canyon focus flashed at a moving silhouette: '+focusFlash);
            gl.activeTexture(gl.TEXTURE2);
            gl.bindTexture(gl.TEXTURE_2D,clearFocus.texture);
            gl.activeTexture(gl.TEXTURE0);
            if (focusProbe(.155).every((value,i)=>Math.abs(value-firstFocus[i])<3))
                throw Error('Canyon focus mask did not defocus the terrain');
            for (const boundary of [.35,.516667,.683333,.85]) {
                const [under, over] = [boundary-.0001,boundary+.0001].map(focusProbe);
                if (under.some((value,i)=>Math.abs(value-over[i])>1))
                    throw Error('Canyon focus jumped at a cone boundary');
            }
            // The same lens radius should retain more fine texture with a denser cone.
            for (let y=0; y<size; y++) for (let x=0; x<size; x++)
                probe[(y*size+x)*4+2] = 127.5+127.5*Math.sin(x*Math.PI/8);
            gl.bindTexture(gl.TEXTURE_2D,lightTexture);
            gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.FLOAT,
                    Float32Array.from(probe,value=>value/255));
            filterLevels(lightTexture,size,4);
            function textureContrast(samples,limit) {
                filterCones(lightTexture,size,samples,limit);
                gl.bindFramebuffer(gl.FRAMEBUFFER,focusResult.framebuffer);
                gl.viewport(0,0,size,size);
                gl.uniform1i(post('focusSamples'),samples);
                gl.uniform1f(post('softness'),.35);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const stripe = new Uint8Array(128*4);
                gl.readPixels(centre-64,centre,128,1,gl.RGBA,gl.UNSIGNED_BYTE,stripe);
                return stripe.reduce((sum,item,i)=>i%4===2 ? sum+Math.abs(item-127.5) : sum,0)/128;
            }
            for (const samples of [4,12]) {
                const stock = textureContrast(samples,256), upgraded = textureContrast(samples);
                if (upgraded<=stock*1.12) throw Error('Canyon lost detail while defocusing: '+stock+' -> '+upgraded);
            }
            checkCanyonTile(gl, post, lightTexture, lightResult, filterLevels, filterMask, filterCones, size);
            // The current frame has the same red everywhere. Any red edge comes from history.
            for (let i=0; i<probe.length; i+=4) {
                probe[i] = skyRed;
                probe[i+1] = (i/4)%size >= centre ? 181 : 0;
                probe[i+2] = 0;
                probe[i+3] = 0;
            }
            gl.bindTexture(gl.TEXTURE_2D,lightTexture);
            gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.FLOAT,
                    Float32Array.from(probe,value=>value/255));
            filterLevels(lightTexture,size,4);
            gl.useProgram(filterProgram);
            gl.uniform3f(focusFilter('skyColour'),(skyRed+.3)/255,0,0);
            filterMask();
            filterCones(lightTexture,size,12);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,previous.texture);
            gl.activeTexture(gl.TEXTURE0);
            gl.bindFramebuffer(gl.FRAMEBUFFER,focusResult.framebuffer);
            gl.viewport(0,0,size,size);
            const seam = new Uint8Array(128*4);
            for (const retention of [.4,Math.sqrt(.4)]) for (const [samples, softness] of [[1,0],[12,.15],[12,1]]) {
                gl.uniform1i(post('focusSamples'),samples);
                gl.uniform1f(post('softness'),softness);
                gl.uniform1f(post('retention'),retention);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(centre-64,centre,128,1,gl.RGBA,gl.UNSIGNED_BYTE,seam);
                const red = seam.filter((_,i)=>i%4===0), green = seam.filter((_,i)=>i%4===1);
                const trailRed = Math.round(skyRed+(255-skyRed)*retention);
                if (red[0]!==skyRed || green[0]!==0 || Math.abs(red[127]-trailRed)>1
                        || Math.abs(green[127]-181*(1-retention))>1)
                    throw Error('Canyon lost clear sky or the specified terrain trail');
                const step = Math.max(...red.slice(1).map((value,i)=>Math.abs(value-red[i])));
                if (samples===1 && Math.abs(step-(trailRed-skyRed))>1)
                    throw Error('Canyon softened focused history');
                if (softness===1 && (step>7 || green.some((v,i)=>v+1<Math.max(...green.slice(0,i)))))
                    throw Error('Canyon drew an outline over a defocused ridge: '+step+' / '+green);
            }
            gl.uniform1f(post('retention'),.4);
            gl.uniform1f(post('softness'),1);
            // Only the softened, current-frame green ridge may show through clear sky.
            // The weak reflection maps the ridge through the mirrored edge of the source.
            for (let i=0; i<probe.length; i+=4) {
                const x = (i/4)%size;
                probe[i+1] = x>=centre-16 && x<centre+144 ? 255 : 0;
            }
            gl.bindTexture(gl.TEXTURE_2D,lightTexture);
            gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.FLOAT,
                    Float32Array.from(probe,value=>value/255));
            filterLevels(lightTexture,size,4);
            filterMask();
            filterCones(lightTexture,size,12);
            gl.bindFramebuffer(gl.FRAMEBUFFER,lightResult.framebuffer);
            gl.viewport(0,0,size,size);
            gl.uniform3f(post('skyColour'),skyRed/255,0,0);
            const wisp = new Float32Array(128*4);
            function skyWisp(samples, gain, scale) {
                gl.uniform1i(post('focusSamples'),samples);
                gl.uniform1f(post('presetRetention'),gain/.75);
                gl.uniform1f(post('presetMinScale'),scale);
                gl.uniform4f(post('skyTransform'),scale===1 ? -2.5 : -.06,0,0,-scale);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(64,centre,128,1,gl.RGBA,gl.FLOAT,wisp);
                return wisp.filter((_,i)=>i%4===1);
            }
            const clearWisp = skyWisp(12,0,1);
            const softWisp = skyWisp(12,.4,1);
            const peakWisp = Math.max(...softWisp);
            if (clearWisp.some(value=>value!==0) || !softWisp.every(Number.isFinite)
                    || peakWisp<.5/255 || peakWisp>4.1/255
                    || softWisp[0]!==0 || softWisp[127]!==0
                    || softWisp.filter(value=>value>0 && value<peakWisp*.75).length<4
                    || wisp.some((value,i)=>i%4===0 && Math.abs(value-skyRed/255)>.0001)) {
                throw Error('Canyon sky reflection lost its soft, limited current-frame glow: '+peakWisp);
            }
            if (skyWisp(12,.4,.01).some(value=>value!==0) || skyWisp(1,.4,1).some(value=>value!==0))
                throw Error('Canyon reflected clear sky without a soft, weak-warp source');
            checkCanyonFeedback(gl, post, floatTarget, bindCones);
            gl.uniform1f(post('presetRetention'),0);
            gl.uniform1f(post('presetMinScale'),1);
            // A defocused Volcano fold crosses the exact sky colour inside a still-visible ridge.
            const foldSky = .125, fold = floatTarget(3,[foldSky,0,0,1]);
            const foldRow = new Float32Array([foldSky-1/64,0,0,1, foldSky,0,0,1, foldSky+1/64,0,0,1]);
            gl.texSubImage2D(gl.TEXTURE_2D,0,0,1,3,1,gl.RGBA,gl.FLOAT,foldRow);
            const surround = floatTarget(1,[foldSky+.25,0,0,1]), foldResult = floatTarget(3,[0,0,0,1]);
            bindCones([fold.texture,surround.texture,surround.texture,surround.texture]);
            gl.bindTexture(gl.TEXTURE_2D,fold.texture);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,previous.texture);
            gl.activeTexture(gl.TEXTURE2);
            gl.bindTexture(gl.TEXTURE_2D,clearFocus.texture);
            gl.activeTexture(gl.TEXTURE0);
            gl.uniform3f(post('skyColour'),foldSky,0,0);
            gl.uniform1i(post('focusSamples'),4);
            gl.uniform1f(post('softness'),.35);
            gl.uniform1f(post('retention'),.4);
            feedbackScale(1,1);
            gl.viewport(0,0,3,3);
            const foldPixels = new Float32Array(12);
            for (const coverage of [255,0]) {
                paint(clearFocus,[0,coverage,0,255]);
                gl.bindFramebuffer(gl.FRAMEBUFFER,foldResult.framebuffer);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(0,1,3,1,gl.RGBA,gl.FLOAT,foldPixels);
                const [left, middle, right] = [foldPixels[0],foldPixels[4],foldPixels[8]];
                if (coverage ? middle < foldSky+.1 || Math.max(Math.abs(left-middle), Math.abs(right-middle))>.02
                             : Math.abs(middle-foldSky)>.001)
                    throw Error('Canyon cut a trail through a dark fold or leaked into clear sky: '+[coverage,left,middle,right]);
            }
            // Light from a distant ridge can reach the broad cones beyond the local terrain.
            paint(clearFocus,[0,128,0,255]);
            bindCones([fold.texture,fold.texture,surround.texture,surround.texture]);
            gl.bindTexture(gl.TEXTURE_2D,fold.texture);
            gl.bindFramebuffer(gl.FRAMEBUFFER,foldResult.framebuffer);
            gl.drawArrays(gl.TRIANGLES,0,3);
            gl.readPixels(0,1,3,1,gl.RGBA,gl.FLOAT,foldPixels);
            if (Math.abs(foldPixels[4]-foldSky)>.001)
                throw Error('Canyon pulled a distant highlight across a clear shoulder');
            gl.uniform1f(post('retention'),0);
            checkCanyonLens(gl, post, floatTarget, bindCones);
            // Compare the full stock grain with the reduced, neutral live lens grain.
            const grainTarget = target(256,128);
            const grainBody = floatTarget(1,[foldSky,foldSky,foldSky,1]);
            bindCones(Array(4).fill(grainBody.texture));
            gl.bindTexture(gl.TEXTURE_2D,grainBody.texture);
            gl.bindFramebuffer(gl.FRAMEBUFFER,grainTarget.framebuffer);
            gl.viewport(0,0,256,128);
            gl.uniform1f(post('softness'),1);
            gl.uniform1i(post('nativeResolution'),false);
            function grainFrame(phase, sky, gain=1) {
                gl.uniform3f(post('skyColour'),sky,sky,sky);
                gl.uniform3f(post('grain'),phase,0,gain);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const pixels = new Uint8Array(256*128*4);
                gl.readPixels(0,0,256,128,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
                if (pixels.some((v,i)=>i%4<3 && v!==pixels[i-i%4]))
                    throw Error('Canyon grain tinted a neutral surface');
                return pixels.filter((_,i)=>i%4===0);
            }
            const grainStart = grainFrame(0,0), grainNext = grainFrame(43,0);
            const meanGrain = grainStart.reduce((sum,v)=>sum+v,0)/grainStart.length;
            if (Math.min(...grainStart)!==28 || Math.max(...grainStart)!==36 || Math.abs(meanGrain-32)>.3
                    || grainStart.filter((value,i)=>value!==grainNext[i]).length<.75*grainStart.length
                    || grainFrame(43,foldSky).some(value=>value!==32))
                throw Error('Canyon lens grain lost its intensity, motion, or clear sky');
            const subtle = grainFrame(43,0,.25);
            if (Math.min(...subtle)!==31 || Math.max(...subtle)!==33
                    || subtle.slice(128).every((v,i)=>subtle[i]===v)
                    || grainFrame(43,foldSky-6/255,.25).some(v=>v!==32))
                throw Error('Canyon grain tiled or swamped a faint edge');
            gl.uniform3f(post('grain'),0,0,0);
            // Reference codes for D65 sRGB -> BT.2020 -> ST 2084, with 203 nit white and an 812 nit peak.
            // The input colors are exactly representable as FP16, including values above SDR white.
            const patches = [
                [[0, 0, 0], [0, 0, 0]],
                [[.015625, .0390625, .041015625], [109, 127, 131]],
                [[.5, .5, .5], [437, 437, 437]],
                [[1, 1, 1], [594, 594, 594]],
                [[1, 0, 0], [545, 335, 225]],
                [[0, 1, 0], [479, 585, 355]],
                [[0, 0, 1], [296, 201, 582]],
                [[1.5, 1.5, 1.5], [695, 695, 695]],
                [[3, 3, 3], [746, 746, 746]],
                [[4, 2, .5], [746, 633, 447]],
            ];
            const hdr = program(shaders[0], shaders[8]);
            const hdrProgram = gl.getParameter(gl.CURRENT_PROGRAM);
            const output = gl.createTexture();
            gl.bindTexture(gl.TEXTURE_2D, output);
            gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGB10_A2, patches.length, 1);
            gl.bindFramebuffer(gl.FRAMEBUFFER, gl.createFramebuffer());
            gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, output, 0);
            if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE) {
                throw Error('10-bit HDR test target is incomplete');
            }
            gl.activeTexture(gl.TEXTURE0);
            const stripTexture = gl.createTexture();
            gl.bindTexture(gl.TEXTURE_2D, stripTexture);
            const strip = new Float32Array(patches.flatMap(([rgb]) => [...rgb, 1]));
            gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, patches.length, 1, 0, gl.RGBA, gl.FLOAT, strip);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
            gl.uniform1i(hdr('uScene'), 0);
            gl.viewport(0, 0, patches.length, 1);
            function readHDRStrip() {
                gl.drawArrays(gl.TRIANGLES, 0, 3);
                const samples = new Uint32Array(patches.length);
                gl.readPixels(0, 0, patches.length, 1, gl.RGBA, gl.UNSIGNED_INT_2_10_10_10_REV, samples);
                return samples;
            }
            const rgbCodes = code => [code & 1023, (code >>> 10) & 1023, (code >>> 20) & 1023];
            const codes = readHDRStrip();
            patches.forEach(([rgb, expected], i) => {
                const actual = rgbCodes(codes[i]);
                if (actual.some((v, c) => Math.abs(v - expected[c]) > 1) || (codes[i] >>> 30) !== 3) {
                    throw Error('HDR input ' + rgb + ' returned ' + actual + ', expected ' + expected);
                }
            });
            gl.uniform1f(hdr('uWideGamut'), 1);
            const wideCodes = readHDRStrip();
            for (const i of [0,2,3,7,8]) {
                if (wideCodes[i] !== codes[i]) throw Error('Wide HDR tinted or changed neutral patch '+i);
            }
            function xyz(code, adjustment=0) {
                const [r,g,b] = rgbCodes(code).map(value => {
                    const p = (Math.max(0,value+adjustment)/1023)**(32/2523);
                    return (Math.max(0,p-3424/4096)/(2413/128-2392/128*p))**(16384/2610);
                });
                return [.636958*r+.144617*g+.168881*b, .262700*r+.677998*g+.059302*b, .028073*g+1.060985*b];
            }
            // Red and green can reach P3 chromaticities beyond sRGB without raising luminance.
            for (const [i,axis,srgbLimit] of [[4,0,.64],[5,1,.60]]) {
                const wide = wideCodes[i], original = codes[i], colour = xyz(wide);
                if (colour[axis]/colour.reduce((sum,value)=>sum+value,0) <= srgbLimit+.01)
                    throw Error('Wide HDR did not extend the gamut for '+patches[i][0]);
                if (xyz(wide,-1)[1] > xyz(original,1)[1] || xyz(original,-1)[1] > xyz(wide,1)[1])
                    throw Error('Wide HDR changed luminance for '+patches[i][0]);
            }
            gl.useProgram(postProgram);
            gl.uniform1i(post('toDisplay'),true);
            gl.uniform1i(post('nativeResolution'),true);
            gl.uniform1i(post('focusSamples'),1);
            for (const [amount, expected] of [[0,codes],[1,wideCodes]]) {
                gl.uniform1f(post('uWideGamut'),amount);
                const directCodes = readHDRStrip();
                if (expected.some((value,i)=>value!==directCodes[i]))
                    throw Error('Direct Canyon output changed HDR colors at gamut '+amount);
            }
            gl.useProgram(hdrProgram);
            gl.uniform1i(hdr('uOutput'),2);
            gl.uniform1f(hdr('uWideGamut'),0);
            const p3Codes = readHDRStrip();
            for (const [i, expected] of [[0,[0,0,0]], [4,[939,205,142]], [5,[468,1006,304]], [6,[0,0,982]]]) {
                if (rgbCodes(p3Codes[i]).some((value,c)=>Math.abs(value-expected[c])>1))
                    throw Error('Display P3 conversion changed patch ' + i);
            }
            gl.uniform1f(hdr('uWideGamut'),1);
            const wideP3 = readHDRStrip();
            if (wideP3[2] !== p3Codes[2] || rgbCodes(wideP3[4])[0] <= rgbCodes(p3Codes[4])[0] + 15)
                throw Error('Display P3 lost the wider red or changed neutral grey');
            gl.uniform1i(hdr('uEightBitOutput'),1);
            const eightBitP3 = readHDRStrip();
            for (let i = 0; i < wideP3.length; i++) {
                if (rgbCodes(eightBitP3[i]).some((value,c)=>Math.abs(value-rgbCodes(wideP3[i])[c])>5))
                    throw Error('The 8-bit P3 fallback changed a colour');
            }
            gl.useProgram(postProgram);
            gl.uniform1i(post('uOutput'),2);
            gl.uniform1f(post('uWideGamut'),1);
            if (readHDRStrip().some((word,i)=>word!==wideP3[i])) throw Error('Direct Canyon output differs in P3');

            target(patches.length,1);
            gl.bindTexture(gl.TEXTURE_2D,stripTexture);
            gl.useProgram(hdrProgram);
            gl.uniform1i(hdr('uOutput'),1);
            const [sdrStandard, sdrWide] = [0,1].map(amount => {
                gl.uniform1f(hdr('uWideGamut'),amount);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const samples=new Uint8Array(patches.length*4);
                gl.readPixels(0,0,patches.length,1,gl.RGBA,gl.UNSIGNED_BYTE,samples);
                return samples;
            });
            if (sdrStandard.some((value,i)=>value!==sdrWide[i])) throw Error('Gamut expansion changed sRGB output');
            const linear = v => v <= .04045 ? v/12.92 : ((v+.055)/1.055)**2.4;
            const glow = [...sdrStandard.slice(-4,-1)];
            const glowReference = patches.at(-1)[0].map(linear);
            for (let c = 1; c < 3; c++) {
                const expected = glowReference[c]/glowReference[0] * linear(glow[0]/255);
                const low = linear(Math.max(0,glow[c]-1)/255), high = linear(Math.min(255,glow[c]+1)/255);
                if (expected < low || expected > high)
                    throw Error('SDR highlight roll-off altered hue: '+glow);
            }
            // A smooth, dark gradient that takes 24 columns to cross one 10-bit PQ code.
            // Pass it through both production stages to catch quantization before the final dither.
            const cache = target(64, 32, gl.RGBA16F);
            const dark = new Float32Array(64 * 32 * 4);
            for (let i = 0; i < dark.length; i += 4) {
                const x = (i / 4) % 64;
                dark.fill(x < 8 ? 0 : (1024 + x) / 32768, i, i + 3);
                dark[i + 3] = 1;
            }
            gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
            gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, 64, 32, 0, gl.RGBA, gl.FLOAT, dark);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
            const backdrop = program(shaders[0], home['backdropFragment.frag']);
            gl.uniform1f(backdrop('uCacheLevels'), 0);
            gl.viewport(0, 0, 64, 32);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
            const cached = new Float32Array(64 * 4);
            gl.readPixels(0, 16, 64, 1, gl.RGBA, gl.FLOAT, cached);
            for (let x = 12; x < 60; x++) {
                if (Math.abs(cached[x * 4] - dark[x * 4]) > 1 / 65536) {
                    throw Error('Backdrop cache lost a gradient step at ' + x + ': ' + cached[x * 4]);
                }
            }
            const display = program(shaders[0], shaders[8]);
            gl.viewport(0, 0, 64, 128);
            for (const sdr of [false, true]) {
                const mode = sdr ? 'SDR' : 'HDR';
                target(64, 128, sdr ? gl.RGBA8 : gl.RGB10_A2);
                gl.bindTexture(gl.TEXTURE_2D, cache.texture);
                gl.uniform1i(display('uOutput'), sdr ? 1 : 0);
                gl.uniform1i(display('uEightBitOutput'), sdr ? 1 : 0);
                const frames = Array.from({length: 2}, () => sdr ? new Uint8Array(64 * 128 * 4) : new Uint32Array(64 * 128));
                for (const frame of frames) {
                    gl.drawArrays(gl.TRIANGLES, 0, 3);
                    gl.readPixels(0, 0, 64, 128, gl.RGBA, sdr ? gl.UNSIGNED_BYTE : gl.UNSIGNED_INT_2_10_10_10_REV, frame);
                }
                if (frames[0].some((v, i) => v !== frames[1][i])) throw Error(mode + ' gradient shimmered between frames');
                // ST 2084 reference codes use 203-nit white; SDR uses the source sRGB value directly.
                for (const [x, pq] of [[3, 0], [21, 120.255], [29, 120.590], [45, 121.254], [53, 121.583]]) {
                    const expected = sdr ? dark[x * 4] * 255 : pq;
                    let sum = 0;
                    for (let y = 0; y < 128; y++) {
                        const i = y * 64 + x;
                        const word = frames[0][i];
                        const [r, g, b] = sdr ? frames[0].subarray(4*i, 4*i+3) :
                                [word & 1023, (word >>> 10) & 1023, (word >>> 20) & 1023];
                        if (r !== g || r !== b || Math.abs(r - expected) >= 1) {
                            throw Error(mode + ' dither tinted or clipped a neutral at ' + x);
                        }
                        sum += r;
                    }
                    if (Math.abs(sum / 128 - expected) > .12) throw Error(mode + ' gradient band at column ' + x + ': ' + sum / 128);
                }
            }
            // sRGB can keep the same 10-bit window when leaving HDR. Exercise both final output paths.
            const rampWidth = 1024;
            const ramp = target(rampWidth, 1, gl.RGB10_A2);
            const rampWords = Uint32Array.from({length: rampWidth}, (_, x) => 0xc0000000 | x << 20 | x << 10 | x);
            gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, rampWidth, 1, gl.RGBA, gl.UNSIGNED_INT_2_10_10_10_REV, rampWords);
            target(rampWidth, 1, gl.RGB10_A2);
            gl.bindTexture(gl.TEXTURE_2D, ramp.texture);
            gl.viewport(0, 0, rampWidth, 1);
            for (const [shader, uniform] of [[hdrProgram, hdr], [postProgram, post]]) {
                gl.useProgram(shader);
                gl.uniform1i(uniform('uOutput'), 1);
                gl.uniform1i(uniform('uEightBitOutput'), 0);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
                const result = new Uint32Array(rampWidth);
                gl.readPixels(0, 0, rampWidth, 1, gl.RGBA, gl.UNSIGNED_INT_2_10_10_10_REV, result);
                const belowShoulder = result.subarray(0, 980);
                if (new Set(belowShoulder).size < 975
                        || belowShoulder.some((word, x) => rgbCodes(word).some(v => Math.abs(v - x) > 1)))
                    throw Error('10-bit sRGB lost distinct grey shades');
            }
            // Exercise the common output conversion on 1,024 exact FP16 greys,
            // each dithered at 256 positions. Includes Volvic sky at 92% gain.
            {
                const w = 1024, h = 256;
                const neutral = target(w, 1, gl.RGBA16F);
                const greys = Float32Array.from({length: w * 4}, (_, i) =>
                    (i & 3) === 3 ? 1 : (1024 + (i >> 2)) / 2048);
                gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, w, 1, gl.RGBA, gl.FLOAT, greys);
                gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
                gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
                target(w, h, gl.RGB10_A2);
                gl.bindTexture(gl.TEXTURE_2D, neutral.texture);
                gl.viewport(0, 0, w, h);
                gl.useProgram(hdrProgram);
                gl.uniform1i(hdr('uEightBitOutput'), 0);
                gl.uniform1f(hdr('uWideGamut'), 1);
                const result = new Uint32Array(w * h);
                for (const mode of [0, 2]) {
                    gl.uniform1i(hdr('uOutput'), mode);
                    gl.drawArrays(gl.TRIANGLES, 0, 3);
                    gl.readPixels(0, 0, w, h, gl.RGBA, gl.UNSIGNED_INT_2_10_10_10_REV, result);
                    for (const word of result) {
                        const [r, g, b] = rgbCodes(word);
                        if (r !== g || g !== b) throw Error('Output mode ' + mode + ' tinted grey ' + [r, g, b]);
                    }
                    if (result[0] === result[w - 1]) throw Error('Neutral ramp missing for output ' + mode);
                }
            }
            checkCanyonMesh(gl, compile, shaders[5], shaders[6]);
            checkHomeColours(gl, program, target, home, months);
            checkVisualizerGlare(gl, program, target, shaders[0], shaders[11], shaders[12], shaders[4],
                shaders[14], shaders[15], shaders[2], shaders[16], shaders[17]);
            checkAddonScenes(gl, program, target, addons, allseeingShapes, modularLayout);
            return {pixels, day, night, image, boxErrors, filteredErrors, focusFlash, error: gl.getError()};
        }, { shaders: ['fullscreenVertex.vert','musicBackground.frag','gaiaVertex.vert','gaiaFragment.frag',
                'sceneBlend.frag','canyonTerrain.vert','canyonTerrain.frag','canyonFinish.frag','displayOutput.frag',
                'canyonDownsample.frag','canyonFocus.frag','visualizerGlareDown.frag','visualizerGlareSum.frag',
                'canyonCone.frag','addonGlareBlur.frag','addonGlareSeed.frag','gaiaGlareCompose.frag',
                'addonGlareSum.frag'].map(shader),
            maps: ['surface','clouds','cities','water'].map(name => fs.readFileSync(path.join(assets,'gaia',name+'.ktx')).toString('base64')),
            home: Object.fromEntries(['fullscreenVertex.vert','monthlyBackground.frag','systemBackground.frag','backdropFragment.frag',
                    'particleVertex.vert','particleFragment.frag','glareVertex.vert','glareFragment.frag',
                    'waveVertex.vert','waveFragment.frag','compositeFragment.frag'].map(name => [name, shader(name)])),
            months: fs.readFileSync(path.join(assets, 'monthly.rgba')).toString('base64'),
            allseeingShapes: fs.readFileSync(path.join(assets, 'allseeing-shapes.bin')).toString('base64'),
            modularLayout: fs.readFileSync(path.join(assets, 'modular-layout.bin')).toString('base64'),
            addons: Object.fromEntries(['alienCells.vert', 'alienCells.frag', 'allseeing.vert', 'modular.vert',
                'patternStroke.frag', 'fibre.vert', 'fibre.frag', 'consciousTrail.vert', 'consciousTrail.frag',
                'fullscreenVertex.vert','consciousCanvas.frag',
                'odysseyDistort.vert','sceneBlend.frag',
                'odysseyStrip.vert', 'odysseyStrip.frag','odysseyShade.vert','odysseyShade.frag'].map(name => [name, shader(name)])) });
        const expected = [[19,14,26,255],[35,25,48,255],[88,70,128,255],[118,91,165,255]];
        const rows = [1, 8, 24, 30];
        result.pixels.forEach((pixel,i) => pixel.forEach((value,c) => {
            const y = (rows[i] + .5) / 32;
            const exposure = i === 3 ? 1 : .8; // noon or within 31 calendar units of midnight
            const target = c === 3 ? 255 : 255 * Math.min(1, (expected[i][c] / 255 * y)**2 * [2.13,1.41,1.31][c] * exposure);
            assert.ok(Math.abs(value - target) < 1.6, JSON.stringify(result.pixels));
        }));
        assert.equal(result.error,0);
        console.log('Moving highlight error (4 / 12 samples): '+result.boxErrors.map(v=>v.rms.toFixed(2)).join(' / ')+
                ' before, '+result.filteredErrors.map(v=>v.rms.toFixed(2)).join(' / ')+' after.');
        console.log('Canyon moving focus edge: '+result.focusFlash+' levels of peak change.');
        assert.ok(result.day.bright>12000, JSON.stringify(result.day));
        assert.ok(result.day.darkSky/result.day.sky>.98);
        assert.ok(result.night.bright<result.day.bright/3, JSON.stringify(result.night));
        if (process.argv[3]) fs.writeFileSync(process.argv[3], Buffer.from(result.image.split(',')[1],'base64'));
        console.log('Home palettes, waves, sparkles, visualizers, scene blending, SDR and 10-bit HDR output passed.');
    } finally { await browser.close(); }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
