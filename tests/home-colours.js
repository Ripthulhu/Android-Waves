// Browser-side pixel checks, loaded by visual-players.cjs into its WebGL 2 test page.
function checkHomeColours(gl, program, shaders, months) {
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
    }
}
