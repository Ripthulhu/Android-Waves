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
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);

    // Face both lights at the camera. At the sprite centre the body and glare have analytic colours.
    const center = shaders['fullscreenVertex.vert'].replace('void main()', `
        out vec2 vFocus; out float vFade;
        out vec3 vPosition, vNormal, vViewNormal;
        out mediump float vBackdropTransmission;
        void main()`).replace('vUV=p;', `
            vUV=vec2(.5); vFocus=vec2(0.); vFade=1.; vBackdropTransmission=.5;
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

function checkHomeWaves(gl, program, target, shaders) {
    const fullscreen = shaders['fullscreenVertex.vert'];
    const lightVertex = fullscreen.replace('void main()', `
        uniform float testLight;
        out highp vec4 vLightParams;
        out mediump float vEdge;
        out highp float vSourceClipX;
        void main()`).replace('vUV=p;', 'vLightParams=vec4(testLight,0.,.5,.5); vEdge=1.; vSourceClipX=0.;');
    const wave = program(lightVertex, shaders['waveFragment.frag']);
    const width = 64, height = 32;
    const scene = target(width, height, gl.RGBA16F);
    const material = target(1, 1, gl.RGBA16F);
    gl.clearBufferfv(gl.COLOR, 0, [1, 1, 0, 1]);
    const read = (x, y) => {
        const rgba = new Float32Array(4);
        gl.readPixels(x, y, 1, 1, gl.RGBA, gl.FLOAT, rgba);
        return rgba;
    };
    function expectTint(label, rgb) {
        const [r, g, b] = rgb;
        if (!rgb.every(Number.isFinite) || Math.abs(g - .6 * r) > .002 || Math.abs(b - .3 * r) > .002) {
            throw Error(label + ' changed the Home ribbon tint: ' + rgb);
        }
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, scene.framebuffer);
    gl.viewport(0, 0, width, height);
    gl.uniform1f(wave('uBrightness'), 1);
    gl.uniform3f(wave('uWave'), 1, .6, .3);
    gl.enable(gl.SCISSOR_TEST);
    gl.scissor(0, 14, width, 4);
    let previous = 0;
    for (const light of [.085, .115, .145, .5]) {
        gl.uniform1f(wave('testLight'), light);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        const fold = read(32, 16);
        expectTint('wave material', fold);
        if (fold[0] <= previous + .015) {
            throw Error('Home ribbon lost light variation at ' + light + ': ' + fold[0]);
        }
        previous = fold[0];
    }
    gl.disable(gl.SCISSOR_TEST);

    // A low-resolution halo extends past the four-pixel ribbon but leaves the far background alone.
    const glow = target(16, 8, gl.RGBA16F);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.enable(gl.SCISSOR_TEST);
    gl.scissor(0, 2, 16, 4);
    gl.clearBufferfv(gl.COLOR, 0, [.1, .06, .03, 1]);
    gl.disable(gl.SCISSOR_TEST);
    const backdrop = target(1, 1, gl.RGBA16F);
    gl.clearBufferfv(gl.COLOR, 0, [.07, .042, .021, 1]);
    const output = target(width, height, gl.RGBA16F);
    const composite = program(fullscreen, shaders['compositeFragment.frag']);
    for (const [unit, uniform, source] of [
        [0, 'uScene', scene], [1, 'uBackdrop', backdrop], [4, 'uHomeGlow', glow],
    ]) {
        gl.activeTexture(gl.TEXTURE0 + unit);
        gl.bindTexture(gl.TEXTURE_2D, source.texture);
        gl.uniform1i(composite(uniform), unit);
    }
    gl.uniform1f(composite('uBrightness'), 1);
    gl.uniform1f(composite('uBackdropScale'), 1);
    gl.uniform1f(composite('uSoftness'), 1.5);
    gl.uniform2f(composite('uTexel'), 1 / width, 1 / height);
    gl.uniform2f(composite('uBand'), .125, .875);
    gl.uniform2f(composite('uIdleBrightness'), 1, 1);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const unlit = read(32, 10);
    gl.uniform1i(composite('uHomeGlowEnabled'), 1);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const fold = read(32, 16), halo = read(32, 10), far = read(32, 5);
    expectTint('Home ribbon composite', fold);
    expectTint('Home ribbon glow', halo);
    if (Math.abs(unlit[0] - .07) > .001 || fold[0] <= .9 || fold[0] > 1
            || halo[0] <= unlit[0] + .02 || Math.abs(far[0] - unlit[0]) > .001) {
        throw Error('Home ribbon lost its SDR highlights or local glow: ' + fold + ' / ' + halo + ' / ' + far);
    }

    gl.uniform1i(composite('uHdr'), 1);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const hdrFold = read(32, 16);
    expectTint('HDR ribbon composite', hdrFold);
    if (hdrFold[0] <= 1) throw Error('Home ribbon lost its HDR highlight headroom: ' + hdrFold);

    gl.uniform1i(composite('uHdr'), 0);
    gl.uniform2f(composite('uIdleBrightness'), .6, 0);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    for (const y of [2, 10, 16]) {
        const dimmed = read(32, y);
        if (unlit.slice(0, 3).some((channel, i) => Math.abs(dimmed[i] - channel * .6) > .001)) {
            throw Error('Zero screensaver wave brightness left a ribbon or halo: ' + dimmed);
        }
    }
    gl.activeTexture(gl.TEXTURE0);
    return {framebuffer: output.framebuffer, background: read(32, 16)};
}
