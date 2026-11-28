// Run the production GLES shaders with WebGL 2. See tests/README.md.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const upstream = path.resolve(process.argv[2]);
const { chromium } = require(require.resolve('playwright', { paths: [upstream] }));
const assets = path.resolve(__dirname, '../app/src/main/assets');
const readShader = name => fs.readFileSync(path.join(assets, 'shaders', name), 'utf8');
const shader = name => readShader(name).replace('#include "displayColour.glsl"', () => readShader('displayColour.glsl'));

async function main() {
    const browser = await chromium.launch({ executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH,
        args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
    try {
        const page = await browser.newPage();
        await page.addScriptTag({ path: path.join(__dirname, 'home-colours.js') });
        await page.addScriptTag({ path: path.join(__dirname, 'canyon-mesh.js') });
        const result = await page.evaluate(async ({ shaders, maps, home, months }) => {
            const canvas = document.createElement('canvas');
            const gl = canvas.getContext('webgl2', { antialias: false, preserveDrawingBuffer: true });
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
            const location = program(shaders[2], shaders[3]);
            const etc = gl.getExtension('WEBGL_compressed_texture_etc');
            if (!etc) throw Error('Renderer needs ETC2 RGB support for the Gaia check');
            for (const [i, name] of ['uSurface','uClouds','uCities'].entries()) {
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
            gl.uniform2f(location('uProjection'),16/9*tangent,tangent);
            gl.uniform1f(location('uDistance'),7.12);
            gl.uniform3f(location('uInitial'),.681,-.040,.731);
            gl.uniform3f(location('uAxis'),-.447,-.756,.478);
            gl.uniform3f(location('uUp'),.075,.997,-.024);
            gl.uniform3f(location('uBias'),-.009,-.006,.008);
            gl.uniform2f(location('uGain'),1,1);
            function frame(angle) {
                gl.uniform1f(location('uAngle'), angle);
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
            // A longitude wrap inside a pixel quad must not select the coarsest Earth mip.
            // The green surface has red lower mips, so a seam is visible in a single channel.
            gl.activeTexture(gl.TEXTURE0);
            gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
            for (let level=0; level<7; level++) {
                const w=64>>level, h=Math.max(1, 32>>level), data=new Uint8Array(w*h*4);
                for (let i=0; i<data.length; i+=4) data[i+(level ? 0 : 1)] = 255;
                gl.texImage2D(gl.TEXTURE_2D,level,gl.RGBA8,w,h,0,gl.RGBA,gl.UNSIGNED_BYTE,data);
            }
            for (const unit of [gl.TEXTURE1, gl.TEXTURE2]) {
                gl.activeTexture(unit);
                gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
                gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array(4));
            }
            gl.uniform1f(location('uAngle'),0);
            gl.uniform3f(location('uBias'),0,0,0);
            gl.uniform3f(location('uUp'),0,1,0);
            gl.uniform1f(location('uDistance'),4);
            const seam = new Uint8Array(32*4);
            for (const longitude of [-.006, 0, .006]) {
                gl.uniform3f(location('uInitial'),longitude,.7,-1);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(304,180,32,1,gl.RGBA,gl.UNSIGNED_BYTE,seam);
                for (let i=0; i<seam.length; i+=4)
                    if (seam[i+1] < 2 || seam[i] > 2) throw Error('Gaia longitude seam '+seam.slice(i,i+3));
            }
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
                gl.blendColor(0,0,0,opacity);
                gl.blendEquation(gl.FUNC_ADD);
                gl.blendFuncSeparate(gl.CONSTANT_ALPHA,gl.ONE_MINUS_CONSTANT_ALPHA,gl.ZERO,gl.ONE);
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
                uniform float testHeight;
                out vec3 world, normal;
                void main() {
                    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                    gl_Position = vec4(p * 2. - 1., 0., 1.);
                    world = vec3(-.5, testHeight, 32.);
                    normal = vec3(0., 1., 0.);
                }`, shaders[6]);
            gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
            const testPalette = gl.createTexture();
            gl.bindTexture(gl.TEXTURE_2D,testPalette);
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,2,1,0,gl.RGBA,gl.UNSIGNED_BYTE,
                    new Uint8Array([255,0,0,255,0,0,255,255]));
            for (const name of [gl.TEXTURE_MIN_FILTER,gl.TEXTURE_MAG_FILTER])
                gl.texParameteri(gl.TEXTURE_2D,name,gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);
            gl.uniform2f(surface('terrainScale'),1,1);
            gl.uniform1f(surface('terrainGain'),1);
            gl.uniform2f(surface('fogDepth'),20,40);
            gl.uniform3f(surface('fogColour'),0,1,0);
            gl.uniform2f(surface('focus'),20,40);
            gl.uniform1f(surface('fadeColour'),1);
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
            // A raised tile on the scan line can produce signed and over-white channels.
            // Check the actual floating-point source seen by the focus filter.
            if (!gl.getExtension('EXT_color_buffer_float')) throw Error('Canyon float readback unavailable');
            target(1,1,gl.RGBA16F);
            gl.bindTexture(gl.TEXTURE_2D,testPalette);
            gl.uniform1f(surface('testHeight'),10);
            gl.uniform3f(surface('eye'),-.5,30,32);
            gl.uniform3f(surface('lineShape'),32,0,0);
            gl.uniform2f(surface('detailScale'),1,1);
            for (const [sdr, red, expected] of [[1,1,1], [0,.7,1.4], [0,2,1.8247963]]) {
                gl.uniform1i(surface('sdrTerrain'),sdr);
                gl.uniform3f(surface('lineColour'),red,.25,0);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const rgba = new Float32Array(4);
                gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,rgba);
                if (Math.abs(rgba[0]-expected) > .002 || rgba[1] !== .5 || rgba[2] !== 0 || rgba[3] !== 0)
                    throw Error('Canyon scan-line colour before focus: '+rgba+' (expected red '+expected+')');
            }
            const post = program(shaders[0], shaders[7]), previous = target();
            const postProgram = gl.getParameter(gl.CURRENT_PROGRAM);
            function focusSize(size, native) {
                gl.uniform3f(post('focusScale'),1/720,1/720,size/720);
                gl.uniform1i(post('nativeResolution'),native);
            }
            focusSize(1,false);
            paint(offscreen,[0,255,0,255]);
            paint(previous,[255,0,0,255]);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,previous.texture);
            gl.activeTexture(gl.TEXTURE0);
            gl.bindTexture(gl.TEXTURE_2D,offscreen.texture);
            gl.bindFramebuffer(gl.FRAMEBUFFER,screen.framebuffer);
            gl.uniform1i(post('previousFrame'),1);
            gl.uniform1f(post('presetMinScale'),1);
            gl.uniform2f(post('feedbackTurn'),1,0);
            gl.uniform2f(post('feedbackScale'),1,1);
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
            // Voyage 04 magnifies a narrow piece of the horizon. A reflection that moves off a
            // pixel can leave a short trail there, but it must not flash across the empty sky.
            const flareHistory = target(64,32), flareScreen = target(64,32);
            paint(flareHistory,[0,0,0,255]);
            gl.enable(gl.SCISSOR_TEST);
            gl.scissor(29,14,6,4);
            paint(flareHistory,[255,255,255,255]);
            gl.disable(gl.SCISSOR_TEST);
            paint(offscreen,[0,0,0,255]);
            gl.activeTexture(gl.TEXTURE1);
            gl.bindTexture(gl.TEXTURE_2D,flareHistory.texture);
            gl.activeTexture(gl.TEXTURE0);
            gl.bindTexture(gl.TEXTURE_2D,offscreen.texture);
            gl.bindFramebuffer(gl.FRAMEBUFFER,flareScreen.framebuffer);
            gl.viewport(0,0,64,32);
            gl.uniform1i(post('focusSamples'),1);
            gl.uniform1f(post('presetMinScale'),.01);
            const sky = new Uint8Array(4), reflection = new Uint8Array(4);
            for (const frames of [.5,1,2]) {
                const weight = .09 ** frames;
                gl.uniform1f(post('retention'),weight);
                gl.uniform2f(post('feedbackScale'),.06 ** frames,.01 ** frames);
                gl.drawArrays(gl.TRIANGLES,0,3);
                gl.readPixels(5,23,1,1,gl.RGBA,gl.UNSIGNED_BYTE,sky);
                gl.readPixels(32,16,1,1,gl.RGBA,gl.UNSIGNED_BYTE,reflection);
                if (sky[0] !== 0 || Math.abs(reflection[0]-255*weight)>1)
                    throw Error('Magnified Canyon feedback leaked into the sky or lost its local trail');
            }
            gl.uniform1f(post('presetMinScale'),1);
            gl.uniform2f(post('feedbackScale'),1,1);
            gl.uniform1f(post('softness'),0);
            // Both Canyon finish paths must preserve over-white highlights at reduced render resolution.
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
            const ridge=floatTarget(2,[3,.25,.5,1]), trail=floatTarget(2,[.5,.75,2,1]);
            focusSize(2,false);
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
                const color=trails ? [1.75,.5,1.25,1] : [3,.25,.5,1];
                const pixels=new Float32Array(4*4*4);
                gl.readPixels(0,0,4,4,gl.RGBA,gl.FLOAT,pixels);
                if (pixels.some((v,i)=>Math.abs(v-color[i%4])>.002)) throw Error('Canyon HDR finish: '+pixels);
            }
            // Defocus should cover the same fraction of the picture at both rendering sizes.
            program(shaders[0],shaders[9]);
            const downsample = gl.getParameter(gl.CURRENT_PROGRAM);
            const mipFramebuffer = gl.createFramebuffer();
            function filterLevels(texture,size,levels) {
                gl.useProgram(downsample);
                gl.bindFramebuffer(gl.FRAMEBUFFER,mipFramebuffer);
                for (let level=1;level<=levels;level++) {
                    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_BASE_LEVEL,level-1);
                    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAX_LEVEL,level-1);
                    gl.framebufferTexture2D(gl.FRAMEBUFFER,gl.COLOR_ATTACHMENT0,gl.TEXTURE_2D,texture,level);
                    if (gl.checkFramebufferStatus(gl.FRAMEBUFFER)!==gl.FRAMEBUFFER_COMPLETE) throw Error('Missing focus mip');
                    gl.viewport(0,0,size>>level,size>>level);
                    gl.drawArrays(gl.TRIANGLES,0,3);
                }
                gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_BASE_LEVEL,0);
                gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAX_LEVEL,levels);
                gl.bindFramebuffer(gl.FRAMEBUFFER,null);
                gl.useProgram(postProgram);
            }
            gl.useProgram(postProgram);
            gl.uniform1f(post('retention'),0);
            gl.bindFramebuffer(gl.FRAMEBUFFER,null);
            gl.viewport(0,0,640,1);
            const edgeWidths = {4: [], 12: []};
            for (const size of [256,768]) {
                focusSize(size,false);
                const edge = gl.createTexture(), bytes = new Uint8Array(size*size*4);
                for (let i=0; i<size*size; i++) if (i%size < size/2) bytes[i*4]=255;
                gl.bindTexture(gl.TEXTURE_2D,edge);
                gl.texStorage2D(gl.TEXTURE_2D,5,gl.RGBA8,size,size);
                gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.UNSIGNED_BYTE,bytes);
                gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR_MIPMAP_LINEAR);
                filterLevels(edge,size,4);
                gl.viewport(0,0,640,1);
                for (const samples of [1,4,12]) for (const softness of [0,1]) {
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
            const size=512, lights=new Uint8Array(size*size*4);
            focusSize(size,true);
            const offsets=[[0,0],[3,3],[7,5]];
            offsets.forEach(([dx,dy],channel)=>{
                for (let y=0;y<4;y++) for (let x=0;x<4;x++) {
                    lights[((256+dy+y)*size+256+dx+x)*4+channel]=255;
                }
            });
            const lightTexture=gl.createTexture();
            gl.bindTexture(gl.TEXTURE_2D,lightTexture);
            gl.texStorage2D(gl.TEXTURE_2D,5,gl.RGBA16F,size,size);
            gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,size,size,gl.RGBA,gl.FLOAT,
                    Float32Array.from(lights, value=>value/255));
            gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR_MIPMAP_LINEAR);
            gl.generateMipmap(gl.TEXTURE_2D);
            gl.viewport(0,0,size,size);
            function phaseError(samples) {
                gl.uniform1i(post('focusSamples'),samples);
                gl.drawArrays(gl.TRIANGLES,0,3);
                const patch=new Uint8Array(48*48*4);
                gl.readPixels(236,236,48,48,gl.RGBA,gl.UNSIGNED_BYTE,patch);
                let error=0, energy=0;
                for (let y=4;y<36;y++) for (let x=4;x<36;x++) {
                    const red=patch[(y*48+x)*4];
                    energy+=red;
                    for (const channel of [1,2]) {
                        const [dx,dy]=offsets[channel];
                        const shifted=patch[((y+dy)*48+x+dx)*4+channel];
                        error+=(shifted-red)**2;
                    }
                }
                if (Math.abs(energy-16*255)>16*255*.08) throw Error('Canyon lost a bright reflection: '+energy);
                return Math.sqrt(error/(2*32*32));
            }
            const boxErrors=[4,12].map(phaseError);
            filterLevels(lightTexture,size,4);
            gl.viewport(0,0,size,size);
            const filteredErrors=[4,12].map(phaseError);
            if (filteredErrors.some((error,i)=>error>=boxErrors[i]*.8))
                throw Error('Canyon moving highlight variation: '+boxErrors+' -> '+filteredErrors);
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
            const output = gl.createTexture();
            gl.bindTexture(gl.TEXTURE_2D, output);
            gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGB10_A2, patches.length, 1);
            gl.bindFramebuffer(gl.FRAMEBUFFER, gl.createFramebuffer());
            gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, output, 0);
            if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE) {
                throw Error('10-bit HDR test target is incomplete');
            }
            gl.activeTexture(gl.TEXTURE0);
            gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
            const strip = new Float32Array(patches.flatMap(([rgb]) => [...rgb, 1]));
            gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, patches.length, 1, 0, gl.RGBA, gl.FLOAT, strip);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
            gl.uniform1i(hdr('uScene'), 0);
            gl.viewport(0, 0, patches.length, 1);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
            const codes = new Uint32Array(patches.length);
            gl.readPixels(0, 0, patches.length, 1, gl.RGBA, gl.UNSIGNED_INT_2_10_10_10_REV, codes);
            patches.forEach(([rgb, expected], i) => {
                const actual = [codes[i] & 1023, (codes[i] >>> 10) & 1023, (codes[i] >>> 20) & 1023];
                if (actual.some((v, c) => Math.abs(v - expected[c]) > 1) || (codes[i] >>> 30) !== 3) {
                    throw Error('HDR input ' + rgb + ' returned ' + actual + ', expected ' + expected);
                }
            });
            gl.useProgram(postProgram);
            gl.uniform1i(post('toDisplay'),true);
            gl.uniform1i(post('nativeResolution'),true);
            gl.uniform1i(post('focusSamples'),1);
            gl.drawArrays(gl.TRIANGLES,0,3);
            const directCodes=new Uint32Array(codes.length);
            gl.readPixels(0,0,patches.length,1,gl.RGBA,gl.UNSIGNED_INT_2_10_10_10_REV,directCodes);
            if (codes.some((value,i)=>value!==directCodes[i])) throw Error('Direct Canyon output changed HDR colors');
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
            gl.uniform1i(backdrop('uMonthlyEnabled'), 1);
            gl.uniform1f(backdrop('uCacheLevels'), 0);
            gl.uniform1f(backdrop('uBackdropScale'), 1);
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
                gl.uniform1i(display('uSdr'), sdr);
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
            checkCanyonMesh(gl, compile, shaders[5]);
            checkHomeColours(gl, program, home, months);
            return {pixels, day, night, image, boxErrors, filteredErrors, error: gl.getError()};
        }, { shaders: ['fullscreenVertex.vert','musicBackground.frag','gaiaVertex.vert','gaiaFragment.frag',
                'sceneBlend.frag','canyonTerrain.vert','canyonTerrain.frag','canyonFinish.frag','displayOutput.frag',
                'canyonDownsample.frag'].map(shader),
            maps: ['surface','clouds','cities'].map(name => fs.readFileSync(path.join(assets,'gaia',name+'.ktx')).toString('base64')),
            home: Object.fromEntries(['fullscreenVertex.vert','monthlyBackground.frag','systemBackground.frag','backdropFragment.frag',
                    'particleVertex.vert','particleFragment.frag','glareVertex.vert','glareFragment.frag'].map(name => [name, shader(name)])),
            months: fs.readFileSync(path.join(assets, 'monthly.rgba')).toString('base64') });
        const expected = [[19,14,26,255],[35,25,48,255],[88,70,128,255],[118,91,165,255]];
        const rows = [1, 8, 24, 30];
        result.pixels.forEach((pixel,i) => pixel.forEach((value,c) => {
            const y = (rows[i] + .5) / 32;
            const target = c === 3 ? 255 : 255 * Math.min(1, (expected[i][c] / 255 * y)**2 * [2.13,1.41,1.31][c]);
            assert.ok(Math.abs(value - target) < 1.6, JSON.stringify(result.pixels));
        }));
        assert.equal(result.error,0);
        console.log('Moving highlight error (4 / 12 samples): '+result.boxErrors.map(v=>v.toFixed(2)).join(' / ')+
                ' before, '+result.filteredErrors.map(v=>v.toFixed(2)).join(' / ')+' after.');
        assert.ok(result.day.bright>12000, JSON.stringify(result.day));
        assert.ok(result.day.darkSky/result.day.sky>.98);
        assert.ok(result.night.bright<result.day.bright/3, JSON.stringify(result.night));
        if (process.argv[3]) fs.writeFileSync(process.argv[3], Buffer.from(result.image.split(',')[1],'base64'));
        console.log('Home palettes, sparkles, visualizers, scene blending, SDR and 10-bit HDR output passed.');
    } finally { await browser.close(); }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
