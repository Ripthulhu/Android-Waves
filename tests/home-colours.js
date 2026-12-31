// Browser-side pixel checks, loaded by visual-players.cjs into its WebGL 2 test page.
function checkHomeColours(gl, program, target, shaders, months) {
    gl.disable(gl.BLEND);
    gl.disable(gl.DITHER);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, 64, 32);
    gl.activeTexture(gl.TEXTURE0);

    function expectPixel(label, x, y, expected) {
        const actual = new Uint8Array(4);
        gl.readPixels(x, y, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, actual);
        if (expected.some((target, i) => Math.abs(target - actual[i]) > 1)) {
            throw Error(label + ' returned ' + actual + ', expected ' + expected);
        }
    }

    // Noon at (50,25) and midnight at (38,2) on each month's first day, from the LG-XMB reference.
    const seasonal = [
        [132,132,132,68,68,68], [141,135,47,77,74,54], [81,119,35,59,66,46], [143,92,104,77,64,66],
        [30,95,30,18,45,18], [101,77,141,78,60,83], [32,145,143,5,48,46], [36,116,142,16,51,59],
        [118,58,128,32,0,42], [147,118,33,81,53,0], [97,76,41,48,32,13], [149,63,51,58,20,15],
    ];
    const monthly = program(shaders['fullscreenVertex.vert'], shaders['monthlyBackground.frag']);
    const array = gl.TEXTURE_2D_ARRAY;
    gl.bindTexture(array, gl.createTexture());
    gl.texImage3D(array, 0, gl.RGBA8, 64, 32, 24, 0, gl.RGBA, gl.UNSIGNED_BYTE,
            Uint8Array.from(atob(months), c => c.charCodeAt(0)));
    gl.texParameteri(array, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(array, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(array, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(array, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.uniform1f(monthly('_Alpha'), 1);
    gl.uniform1f(monthly('_MonthTime'), 0);
    gl.uniform1f(monthly('_NightBrightness'), .4860590100288391);
    seasonal.forEach((expected, month) => {
        const next = (month + 1) % 12;
        gl.uniform1fv(monthly('uLayers'), [month, next, month + 12, next + 12]);
        for (const day of [true, false]) {
            gl.uniform1f(monthly('_DayTime'), day ? 1200 : 0);
            gl.uniform1f(monthly('_NightTime'), day ? 0 : 1200);
            gl.uniform1f(monthly('_NightDayBlend'), day ? 1 : 1 - .4999470114707947);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
            expectPixel('month ' + (month + 1), day ? 50 : 38, day ? 25 : 2,
                    day ? expected.slice(0, 3) : expected.slice(3));
        }
    });

    // SystemPalette supplies linear sRGB to the same shader for both system and custom colors.
    const gradient = program(shaders['fullscreenVertex.vert'], shaders['systemBackground.frag']);
    gl.uniform3fv(gradient('uPalette'), [1, .1, .02, 0, .42, .4, .1, .2, .75]);
    for (const [daylight, lower, upper] of [[1, [195,80,89], [13,89,86]],
                                          [0, [90,33,37], [0,8,8]]]) {
        gl.uniform1f(gradient('uDaylight'), daylight);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        expectPixel('custom palette bottom', 48, 2, lower);
        expectPixel('custom palette top', 48, 29, upper);
    }

    const dimmed = checkHomeWaves(gl, program, target, shaders);
    checkSparkleShape(gl, program, target, shaders);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, 64, 32);

    // Face both lights at the camera. At the sprite centre the body and glare have analytic colours.
    const center = shaders['fullscreenVertex.vert'].replace('void main()', `
        uniform vec2 probe;
        out vec2 vFocus; out float vFade;
        out vec3 vPosition, vNormal, vViewNormal;
        out mediump float vBackdropTransmission;
        void main()`).replace('vUV=p;', `
            vUV=vec2(.5)+probe; vFocus=vec2(0.); vFade=1.; vBackdropTransmission=.5;
            vPosition=vec3(0.); vNormal=vec3(0.,0.,1.); vViewNormal=vNormal;`);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE,
            new Uint8Array([255, 128, 64, 255]));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    for (const [pass, expected] of [['particle', [110, 50, 23]], ['glare', [40, 13, 4]]]) {
        program(shaders[pass + 'Vertex.vert'], shaders[pass + 'Fragment.frag']);
        const body = program(center, shaders[pass + 'Fragment.frag']);
        gl.uniform4fv(body('uLightPack'), [0,0,1,1, 0,0,0,1, 1,1,0,1, 0,1,0,1]);
        gl.uniform4f(body('uColor'), 1, .5, .25, 1);
        gl.uniform1f(body('uGamma'), 1);
        gl.uniform1f(body('uIridescentExponent'), 1);
        if (pass === 'glare') gl.uniform4f(body('uGlare'), .5, 0, 2, 1);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        expectPixel(pass, 32, 16, expected);
        if (pass === 'glare') {
            // Amplify the faint tail to expose even a sub-code square pedestal.
            gl.uniform4f(body('uGlare'), .201367, 5.44386, .99, 4.44);
            gl.uniform1f(body('uGamma'), 32);
            for (const [x,y] of [[.5,0],[.45,.45]]) {
                gl.uniform2f(body('probe'), x,y);
                gl.clearBufferfv(gl.COLOR, 0, [0,0,0,0]);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
                expectPixel('glare at sprite boundary', 32, 16, [0,0,0]);
            }
        }
        if (pass === 'particle') {
            // Full-brightness sparkles still add to the dimmed background with the ribbon at zero.
            gl.bindFramebuffer(gl.FRAMEBUFFER, dimmed.framebuffer);
            gl.enable(gl.BLEND);
            gl.blendFunc(gl.ONE, gl.ONE);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
            gl.disable(gl.BLEND);
            const actual = new Float32Array(4);
            gl.readPixels(32, 16, 1, 1, gl.RGBA, gl.FLOAT, actual);
            if (expected.some((channel, i) => Math.abs(actual[i] - dimmed.background[i] - channel / 255) > .003)) {
                throw Error('Screensaver wave dimming changed the sparkle brightness: ' + actual);
            }
            gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        }
    }
}

// Rasterize a head-on sprite with each production vertex program. A small
// framebuffer samples the centre and both sides of the actual desktop viewport.
function checkSparkleShape(gl, program, target, shaders) {
    const saved = gl.getParameter(gl.VERTEX_ARRAY_BINDING);
    const vao = gl.createVertexArray();
    gl.bindVertexArray(vao);
    const corners = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, corners);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([0,0, 1,0, 0,1, 1,1]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(2);
    gl.vertexAttribPointer(2, 2, gl.FLOAT, false, 0, 0);
    gl.vertexAttrib4f(1, 0,0,0,1);
    const crop = target(64, 64, gl.RGBA8);
    gl.bindTexture(gl.TEXTURE_2D, null);
    gl.bindFramebuffer(gl.FRAMEBUFFER, crop.framebuffer);
    const pixels = new Uint8Array(64 * 64 * 4);
    const disc = `#version 300 es
        precision highp float;
        in vec2 vUV;
        out vec4 colour;
        void main() {
            float radius = 2. * length(vUV - .5);
            colour = vec4(radius < .9 ? 1. : 0., radius > 1. ? 1. : 0., 0., 1.);
        }`;
    for (const pass of ['particle', 'glare']) {
        const v = program(shaders[pass + 'Vertex.vert'], disc);
        gl.uniform4fv(v('uModelviewProjection'), [1.125,0,0,0, 0,2,0,0, 0,0,0,0, 0,0,-1,2]);
        gl.uniform4fv(v('uModelview'), [1,0,0,0, 0,1,0,0, 0,0,1,-2, 0,0,0,1]);
        // Zero specular exponent gives glare the same diameter at every angle.
        gl.uniform4fv(v('uLightPack'), [0,4,1,8, 0,2,0,75, 2,-7,0,.04, 0,0,0,1]);
        gl.uniform4f(v('uFocus'), 6,7,12,16);
        gl.uniform4f(v('uFocusCurves'), 2.5,1.8,.925,0);
        gl.uniform4f(v('uFrontFacingQuaternion'), 0,0,0,1);
        gl.uniform4f(v('uNearControl'), 13,3.8,.72,0);
        gl.uniform4f(v('uParticleSize'), .10,.10,.10,0);
        gl.uniform4f(v('uGlare'), .2,1,1,4.44);
        for (const [w,h] of [[1920,1080], [6720,2560]]) {
            const fit = 1 - (16/9)*h/w;
            gl.uniform1f(v('uWaveEdgeFit'), fit);
            for (const x of [-.85, 0, .85]) {
                const edge = Math.sign(x) * 2 * Math.max(0, Math.abs(x) - .5);
                const cx = Math.round((1 + x * (1-fit) + edge * fit) * w / 2);
                gl.viewport(32 - cx, 32 - h/2, w, h);
                gl.vertexAttrib4f(0, x * 8.5 / 1.125, 0, -6.5, 1);
                gl.clearBufferfv(gl.COLOR, 0, [0,0,0,0]);
                gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
                gl.readPixels(0,0,64,64,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
                const error = gl.getError();
                if (error) throw Error(pass+' GL error '+error);
                let width = 0, height = 0;
                for (let i=0; i<64; i++) {
                    if (pixels[4*(32*64+i)]) width++;
                    if (pixels[4*(64*i+32)]) height++;
                }
                if (height < 6 || Math.abs(width-height)>1)
                    throw Error(pass+' at '+cx+' on '+w+'×'+h+' measured '+width+'×'+height);
                if (pass === 'particle' && w === 6720 && x === 0) {
                    // Set full near defocus at the same size. Its falloff runs
                    // beyond radius one, including along the axes of the quad.
                    gl.uniform4f(v('uFocus'), 9,10,12,16);
                    gl.clearBufferfv(gl.COLOR, 0, [0,0,0,0]);
                    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
                    gl.readPixels(0,0,64,64,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
                    let core = 0, tail = 0;
                    for (let i=0; i<64; i++) {
                        if (pixels[4*(32*64+i)]) core++;
                        if (pixels[4*(32*64+i)+1]) tail++;
                    }
                    if (Math.abs(width-core)>1 || tail<2)
                        throw Error('Defocused sparkle changed size or lost its tail: '+[width,core,tail]);
                    gl.uniform4f(v('uFocus'), 6,7,12,16);
                }
            }
        }
    }
    gl.bindVertexArray(saved);
    gl.deleteBuffer(corners);
    gl.deleteVertexArray(vao);
    gl.deleteFramebuffer(crop.framebuffer);
    gl.deleteTexture(crop.texture);
}

// A flat sheet and a white lookup make the production wave shaders' coverage
// analytic. The grid spans x = ±1, y = ±.5 at z = .5, with w = 1.
function checkWaveProjection(gl, program, target, shaders, material) {
    const wave = program(shaders['waveVertex.vert'], shaders['waveFragment.frag']);
    const frame = target(1280, 360, gl.RGBA16F);
    const step = 16 / 127, points = [];
    for (let y=0; y<19; y++) for (let x=0; x<19; x++)
        points.push(x*step-1, (y*step-1)/2, .5, 1);
    const controls = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, controls);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA32F, 19, 19, 0, gl.RGBA, gl.FLOAT, new Float32Array(points));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D, material);
    gl.uniform1i(wave('uWaveMaterial'), 1);
    gl.activeTexture(gl.TEXTURE0);
    const samples = [0,1,2,3,4,5,6,7];
    gl.uniform4fv(wave('uBasis'), samples.flatMap(i => [1-i/8, i/8, 0, 0]));
    gl.uniform4fv(wave('uDerivative'), samples.flatMap(() => [-1, 1, 0, 0]));
    gl.uniform3f(wave('uMaterial'), 1, 0, .2/(step*step));
    gl.uniform2f(wave('uSceneScale'), 1, 1);
    const saved = gl.getParameter(gl.ELEMENT_ARRAY_BUFFER_BINDING), mesh = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh);
    for (const grid of [64, 128]) {
        const indices = [];
        for (let row=0; row<grid-1; row++) {
            for (let i=row*grid; i<(row+1)*grid; i++) indices.push(i, i+grid);
            indices.push(0xffff);
        }
        gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(indices), gl.STATIC_DRAW);
        gl.uniform1i(wave('uGrid'), grid);
        // Horizontal offsets from screen centre at source x = .5 and .9.
        // On a double-width span x = .2 stays 64 px out, only the sides stretch.
        for (const [w,fit,shoulder,edge] of [[640,0,160,288], [1280,.5,200,544]]) {
            gl.viewport(0, 0, w, 360);
            gl.uniform1f(wave('uWaveEdgeFit'), fit);
            gl.uniform1f(wave('uPan'), 1/w); // Align samples with pixel centres.
            gl.uniform1f(wave('uLift'), .2 + 1/360);
            gl.clearBufferfv(gl.COLOR, 0, [0,0,0,0]);
            gl.drawElements(gl.TRIANGLE_STRIP, indices.length, gl.UNSIGNED_SHORT, 0);
            for (const [x,y,offset] of [[0,0,0], [.2,0,64], [.5,0,shoulder], [-.9,0,-edge],
                                         [.9,0,edge], [0,-.45,0], [0,.45,0], [.9,.45,edge]]) {
                const px = w/2 + offset, py = 216 + 180*y;
                const taper = Math.min(1, 5*(1-Math.abs(x))) * Math.min(1, 5*(1-2*Math.abs(y)));
                // The normal has length step²/2. Light is proportional to z / distance².
                // Compare against the captured 4096-entry two-channel light encoding.
                const light = .2 * .5 * .5 * taper / (x*x+y*y+.25);
                const lookup = Math.floor(light*4096) * (128/4095);
                const low = Math.floor((lookup%1)*255/4), high = Math.floor(Math.floor(lookup)*255/64);
                const expected = (low/32 + high/2) / 255;
                const rgba = new Float32Array(4);
                gl.readPixels(px, py, 1, 1, gl.RGBA, gl.FLOAT, rgba);
                if (Math.abs(rgba[0]/32 + rgba[1]/2 - expected) > .0015 ||
                        Math.abs(rgba[3]-expected) > .0015)
                    throw Error('Wave grid '+grid+' at '+[px,py]+' on '+w+'×360: '+rgba+' expected '+expected);
            }
        }
    }
    // Sample the original frame through the production projection. On the quarter-size
    // landscape Pixel, source x = .5 is 158.75 px from centre after edge fitting.
    const indexCount = gl.getBufferParameter(gl.ELEMENT_ARRAY_BUFFER, gl.BUFFER_SIZE) / Uint16Array.BYTES_PER_ELEMENT;
    for (const [w,h,x,offset,pan] of [[640,360,.8,256,0], [162,360,.2,64,10], [748,336,.5,159,0]]) {
        const scale = 16/9*h/w;
        gl.viewport(0, 0, w, h);
        gl.uniform2f(wave('uSceneScale'), Math.max(1, scale), 1);
        gl.uniform1f(wave('uWaveEdgeFit'), Math.max(0, 1-scale));
        gl.uniform1f(wave('uPan'), (2*pan+1)/w);
        gl.uniform1f(wave('uLift'), 1/h);
        gl.clearBufferfv(gl.COLOR, 0, [0,0,0,0]);
        gl.drawElements(gl.TRIANGLE_STRIP, indexCount, gl.UNSIGNED_SHORT, 0);
        for (const sign of [-1,0,1]) {
            const rgba = new Float32Array(4), t = (1 + sign*x)/2;
            gl.readPixels(w/2+pan+sign*offset, h/2, 1, 1, gl.RGBA, gl.FLOAT, rgba);
            if (!(rgba[3]>0) || Math.abs(rgba[2]/rgba[3]-t) > .0015)
                throw Error('Wave tint coordinate '+[w,h,sign*x]+' returned '+rgba+', expected '+t);
        }
    }
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, saved);
    gl.deleteBuffer(mesh);
    gl.deleteTexture(controls);
    gl.deleteFramebuffer(frame.framebuffer);
    gl.deleteTexture(frame.texture);
}

function checkHomeWaves(gl, program, target, shaders) {
    const fullscreen = shaders['fullscreenVertex.vert'];
    const lightVertex = fullscreen.replace('void main()', `
        uniform float testLight, testSpan;
        out highp vec4 vLightParams;
        out mediump float vEdge;
        out highp float vSourceClipX;
        void main()`).replace('vUV=p;', `
            float u=(128.5+(p.y*32.-16.5)*testSpan)/512.;
            vLightParams=vec4(testLight,0.,u,.5); vEdge=1.; vSourceClipX=0.;`);
    const wave = program(lightVertex, shaders['waveFragment.frag']);
    const width = 64, height = 32;
    const scene = target(width, height, gl.RGBA16F);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR);
    const material = target(1, 1, gl.RGBA16F);
    gl.clearBufferfv(gl.COLOR, 0, [1, 1, 0, 1]);
    const read = (x, y) => {
        const rgba = new Float32Array(4);
        gl.readPixels(x, y, 1, 1, gl.RGBA, gl.FLOAT, rgba);
        return rgba;
    };
    function expectRGB(label, rgb, expected, tolerance=.002) {
        if (!expected.every((c,i) => Math.abs(rgb[i]-c)<tolerance))
            throw Error(label+' returned '+rgb+', expected '+expected);
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, scene.framebuffer);
    gl.viewport(0, 0, width, height);
    gl.enable(gl.SCISSOR_TEST);
    gl.scissor(0, 14, width, 4);
    // Sample a quadratic highlight at its crest. The average over one
    // pixel is 1 - span²/(12*8²). Very steep folds use the centre value.
    const ridge = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, ridge);
    const curve = Uint8Array.from({length:512}, (_,i) =>
        Math.round(255*Math.max(0, 1-((i-128)/8)**2)));
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.R8, 512, 1, 0, gl.RED, gl.UNSIGNED_BYTE, curve);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.uniform1f(wave('testLight'), .25);
    for (const span of [12, -12, 28, 96, 0]) {
        gl.uniform1f(wave('testSpan'), span);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        const coverage = 3.4*read(32, 16)[3];
        const expected = 3.4*.25*(Math.abs(span)>=28 ? 1 : 1-span*span/(12*64));
        if (!(Math.abs(coverage-expected)<.012))
            throw Error('Wave highlight span '+span+' returned '+coverage+', expected '+expected);
    }
    gl.bindTexture(gl.TEXTURE_2D, material.texture);
    gl.deleteTexture(ridge);
    for (const light of [.085, .115, .145, .75, .5]) {
        gl.uniform1f(wave('testLight'), light);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        const fold = read(32, 16);
        const v = Math.floor(4096*light)*128/4095;
        const low = Math.floor((v%1)*255/4)/255;
        const high = Math.min(1,Math.floor(Math.floor(v)*255/64)/255);
        expectRGB('packed sheet '+light,fold,[low,high],.0006);
    }
    // Two full sheets at the same pixel. Green must saturate before decoding,
    // while the continuous signal used by Purple and FXAA remains independent.
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE,gl.ONE);
    gl.drawArrays(gl.TRIANGLES,0,3);
    gl.disable(gl.BLEND);
    expectRGB('overlapping sheets',read(32,16),[0,2,.5,1]);
    gl.disable(gl.SCISSOR_TEST);
    checkWaveProjection(gl, program, target, shaders, material.texture);
    gl.viewport(0, 0, width, height);

    // A low-resolution halo extends past the four-pixel ribbon but leaves the far background alone.
    const glow = target(16, 8, gl.RGBA16F);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.enable(gl.SCISSOR_TEST);
    gl.scissor(0, 2, 16, 4);
    gl.clearBufferfv(gl.COLOR, 0, [.1, .06, .03, 1]);
    gl.disable(gl.SCISSOR_TEST);
    const backdrop = target(1, 1, gl.RGBA16F);
    gl.clearBufferfv(gl.COLOR, 0, [.5, .25, .125, 1]);
    const output = target(width, height, gl.RGBA16F);
    const composite = program(fullscreen, shaders['compositeFragment.frag']);
    for (const [unit, uniform, source] of [
        [0, 'uScene', scene], [1, 'uBackdrop', backdrop], [3, 'uMusicBackdrop', backdrop], [4, 'uHomeGlow', glow],
    ]) {
        gl.activeTexture(gl.TEXTURE0 + unit);
        gl.bindTexture(gl.TEXTURE_2D, source.texture);
        gl.uniform1i(composite(uniform), unit);
    }
    gl.uniform1f(composite('uBrightness'), 1);
    gl.uniform1f(composite('uRibbon'), 1);
    gl.uniform3f(composite('uHomeTone'),16*1.05/127,1/.899181**2,.738857);
    gl.uniform1f(composite('uSoftness'), 1.5);
    gl.uniform2f(composite('uTexel'), 1 / width, 1 / height);
    gl.uniform2f(composite('uBand'), .125, .875);
    gl.uniform2f(composite('uIdleBrightness'), 1, 1);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const unlit = read(32, 10);
    gl.uniform1i(composite('uHomeGlowEnabled'), 1);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const fold = read(32, 16), halo = read(32, 10), far = read(32, 5);
    // Daytime lookup sampled between texels, then additive bloom and the SDR shoulder.
    expectRGB('day backdrop',unlit,[.498023,.206809,.067972]);
    expectRGB('SDR overlap',fold,[.947115,.656894,.506166]);
    expectRGB('local glow',halo,[.598023,.266809,.097972]);
    expectRGB('distant backdrop',far,unlit);

    gl.uniform1i(composite('uHdr'), 1);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const hdrFold = read(32, 16);
    expectRGB('HDR overlap',hdrFold,[1.138334,.789518,.608359]);
    gl.uniform1i(composite('uHomeGlowEnabled'), 0);
    gl.uniform3f(composite('uHomeTone'),16*1.41/127,1/.999878**2,.699812);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    expectRGB('night backdrop',read(32,10),[.621791,.266471,.088822]);
    const nightFold = read(32,16);
    // The upper softness tap is half off this four-row sheet.
    const energy = 4*(1-.5*.25*.5);
    const purple = [.5+energy*17/24, .25+energy*5/12, .125+energy*2/3];
    for (const music of [.5,1]) {
        gl.uniform1f(composite('uMusicMix'),music);
        gl.drawArrays(gl.TRIANGLES,0,3);
        expectRGB('Home to Purple '+music,read(32,16),purple.map((c,i) =>
            nightFold[i]*(1-music)+c*music),.004);
    }
    gl.uniform1f(composite('uMusicMix'),0);
    gl.uniform3f(composite('uHomeTone'),0,1,.699812);
    gl.drawArrays(gl.TRIANGLES,0,3);
    expectRGB('system and custom colours',read(32,10),[.5,.25,.125]);

    // At night a faint neutral sheet should lift red and green before blue.
    // Use the fixed-point fallback, where the packed channels outresolve alpha.
    gl.activeTexture(gl.TEXTURE0);
    const fixed = target(width,height,gl.RGBA8);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR);
    gl.clearBufferfv(gl.COLOR,0,[0,20/255,5/255,10/255]);
    gl.bindFramebuffer(gl.FRAMEBUFFER,backdrop.framebuffer);
    gl.clearBufferfv(gl.COLOR,0,[.09,.055,.01,1]);
    gl.bindFramebuffer(gl.FRAMEBUFFER,output.framebuffer);
    gl.uniform3f(composite('uHomeTone'),16*1.41/127,1/.999878**2,.699812);
    gl.uniform1i(composite('uHdr'),0);
    gl.uniform1i(composite('uFixedWave'),1);
    gl.uniform3f(composite('uTuning'),.0078125,.0833333,.75);
    gl.uniform1i(composite('uFilter'),1);
    gl.drawArrays(gl.TRIANGLES,0,3);
    expectRGB('night cutoff',read(32,2),[10/255,0,0]);
    expectRGB('night wave edge',read(32,16),[23/255,10/255,0]);

    // Lookup entries 97 and 112 both round to alpha 6/255. Only packed
    // Home light distinguishes this single-row crest from its neighbours.
    gl.bindFramebuffer(gl.FRAMEBUFFER,fixed.framebuffer);
    gl.clearBufferfv(gl.COLOR,0,[2/255,11/255,0,6/255]);
    gl.enable(gl.SCISSOR_TEST);
    gl.scissor(0,16,width,1);
    gl.clearBufferfv(gl.COLOR,0,[31/255,11/255,0,6/255]);
    gl.disable(gl.SCISSOR_TEST);
    gl.bindFramebuffer(gl.FRAMEBUFFER,backdrop.framebuffer);
    gl.clearBufferfv(gl.COLOR,0,[0,0,0,1]);
    gl.bindFramebuffer(gl.FRAMEBUFFER,output.framebuffer);
    gl.uniform3f(composite('uHomeTone'),0,1,.699812);
    gl.uniform1f(composite('uSoftness'),0);
    const crest = fine => .847347*(fine/32+11/2)/255;
    // FXAA smoothstep(2/3) squared, times the configured subpixel gain.
    const shift = .75*(20/27)**2;
    const filtered = crest(31-29*shift), purpleRed = 4*6/255;
    for (const [fixedWave, filter, music, expected] of [
        [1,1,0,filtered], [1,0,0,crest(31)], [0,1,0,crest(31)],
        // Halfway to Purple the contrast has dropped below the AA threshold.
        [1,1,.25,.75*filtered+.25*purpleRed], [1,1,.5,.5*(crest(31)+purpleRed)], [1,1,1,purpleRed]
    ]) {
        gl.uniform1i(composite('uFixedWave'),fixedWave);
        gl.uniform1i(composite('uFilter'),filter);
        gl.uniform1f(composite('uMusicMix'),music);
        gl.drawArrays(gl.TRIANGLES,0,3);
        expectRGB('crest AA '+[fixedWave,filter,music],read(32,16),[expected],.0004);
    }
    gl.uniform1i(composite('uFixedWave'),0);
    gl.uniform1f(composite('uMusicMix'),0);
    gl.uniform1f(composite('uSoftness'),1.5);
    gl.bindTexture(gl.TEXTURE_2D,scene.texture);
    gl.deleteTexture(fixed.texture);
    gl.deleteFramebuffer(fixed.framebuffer);
    gl.bindFramebuffer(gl.FRAMEBUFFER,backdrop.framebuffer);
    gl.clearBufferfv(gl.COLOR,0,[.5,.25,.125,1]);
    gl.bindFramebuffer(gl.FRAMEBUFFER,output.framebuffer);

    gl.uniform1i(composite('uHomeGlowEnabled'), 1);
    gl.uniform3f(composite('uHomeTone'),16*1.05/127,1/.899181**2,.738857);
    gl.uniform2f(composite('uIdleBrightness'), .6, 0);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    for (const y of [2, 10, 16]) {
        const dimmed = read(32, y);
        if (unlit.slice(0, 3).some((channel, i) => Math.abs(dimmed[i] - channel * .6) > .001)) {
            throw Error('Zero screensaver wave brightness left a ribbon or halo: ' + dimmed);
        }
    }
    const background = read(32, 16);
    // Invert the actual widening shader on both shoulders without touching the backdrop.
    const warp = program(fullscreen, shaders['compositeFragment.frag'].replace('void main() {',
        'void main() {outColor=vec4(ribbonX(vUV.x),0.,0.,1.);} void unusedMain() {'));
    gl.bindFramebuffer(gl.FRAMEBUFFER, scene.framebuffer);
    for (const fit of [0,1-2560*16/9/6720,2/3]) {
        gl.uniform1f(warp('uWaveSampleFit'), fit);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        const row = new Float32Array(4*width);
        gl.readPixels(0,16,width,1,gl.RGBA,gl.FLOAT,row);
        for (let i=0; i<width; ++i) {
            const x = 2*row[4*i]-1, shoulder = Math.min(.5,Math.max(0,Math.abs(x)-.25));
            const edge = Math.sign(x)*2*(shoulder*shoulder + Math.max(Math.abs(x)-.75,0));
            const dest = .5+.5*(x*(1-fit)+edge*fit);
            if (Math.abs(dest-(i+.5)/width) > .001) throw Error('Wide wave shoulder at '+i+' fit '+fit);
        }
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, output.framebuffer);
    gl.activeTexture(gl.TEXTURE0);
    return {framebuffer: output.framebuffer, background};
}
