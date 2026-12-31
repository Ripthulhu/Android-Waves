// A bright reflection under the Voyage stripe can exceed the colour of the stripe itself.
function checkCanyonStripe(gl, surface, testPalette) {
    gl.bindTexture(gl.TEXTURE_2D, testPalette);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 1, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE,
            new Uint8Array([255, 255, 255, 255]));
    gl.uniform3f(surface('lineColour'), .44, .55, .63);
    const rgba = new Float32Array(4);
    for (const height of [5, 10, 15, 20, 40]) {
        gl.uniform1f(surface('testHeight'), height);
        gl.uniform3f(surface('eye'), -.5, height + 20, 32);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.FLOAT, rgba);
        if (!(rgba[2] >= .30 && rgba[2] <= .64 && rgba[2] > rgba[1] && rgba[1] > rgba[0]))
            throw Error('Canyon stripe lost its colour at height ' + height + ': ' + rgba);
    }
    // A tall tile during Voyage 01 to 02 used to lose both red and blue.
    // The peak still follows the material, including on brighter and darker sweeps.
    for (const [material, height, peak] of [
        [[255,192,255], 20, 4*.75 - 3*192/255],
        [[0,0,0], 6, .9],
        [[255,255,255], 10, .5],
        [[255,255,255], 20, .375]
    ]) {
        gl.texSubImage2D(gl.TEXTURE_2D, 0, 1, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE,
                new Uint8Array([...material, 255]));
        gl.uniform3f(surface('lineColour'), .6, .75, .65);
        gl.uniform1f(surface('testHeight'), height);
        gl.uniform3f(surface('eye'), -.5, height + 20, 32);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.FLOAT, rgba);
        const expected = [.6, .75, .65].map(c => c * peak / .75);
        if (expected.some((value, i) => Math.abs(rgba[i] - value) > .002))
            throw Error('Voyage stripe over ' + material + ' at height ' + height + ': ' + rgba);
    }
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 1, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE,
            new Uint8Array([0, 0, 255, 255]));
    gl.uniform1f(surface('testHeight'), 10);
    gl.uniform3f(surface('lineColour'), .7, .25, 0);
    gl.uniform3f(surface('eye'), -.5, 70, 32);
}

// Bir B03 has bright, defocused tiles against a sharper blue sky. A tile should
// stay solid after the lens pass, before any history can influence the result.
function checkCanyonTile(gl, post, source, result, filterLevels, filterMask, filterCones, size) {
    const centre = size / 2, patch = new Float32Array(128 * 128 * 4);
    for (let y = 0; y < 128; y++) for (let x = 0; x < 128; x++) {
        const i = (128*y + x) * 4;
        const tile = x >= 55 && x < 73 && y >= 54 && y < 74;
        patch[i+2] = (tile ? 167 : 29) / 255;
        patch[i+3] = tile ? .5 : 0;
    }
    gl.bindTexture(gl.TEXTURE_2D, source);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, centre-64, centre-64, 128, 128, gl.RGBA, gl.FLOAT, patch);
    filterLevels(source, size, 1);
    filterMask();
    filterCones(source, size, 4);
    gl.bindFramebuffer(gl.FRAMEBUFFER, result.framebuffer);
    gl.viewport(0, 0, size, size);
    gl.uniform1i(post('focusSamples'), 4);
    gl.uniform1f(post('softness'), .559);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const row = new Float32Array(48 * 4);
    gl.readPixels(centre-24, centre, 48, 1, gl.RGBA, gl.FLOAT, row);
    const blue = row.filter((_, i) => i % 4 === 2).map(v => 255 * v);
    if (!(blue[24] > 35 && blue[24] < 130 && Math.max(...blue) - blue[24] < 8))
        throw Error('Canyon tile has a hollow centre: ' + blue);
}

// One texel on the desktop's 756 x 288 lens spans almost nine output pixels.
// Check each scale and the blends between them at equal distances from a light.
function checkCanyonLens(gl, post, floatTarget, bindCones) {
    const glow = floatTarget(9,[0,0,0,1]);
    gl.texSubImage2D(gl.TEXTURE_2D,0,4,4,1,1,gl.RGBA,gl.FLOAT,new Float32Array([1,1,1,1]));
    const blank = floatTarget(1,[0,0,0,1]);
    const output = floatTarget(81,[0,0,0,1]);
    bindCones(Array(4).fill(glow.texture));
    gl.bindTexture(gl.TEXTURE_2D,blank.texture);
    gl.activeTexture(gl.TEXTURE2);
    gl.bindTexture(gl.TEXTURE_2D,blank.texture);
    gl.activeTexture(gl.TEXTURE0);
    gl.uniform1i(post('nativeResolution'),false);
    gl.uniform1i(post('focusSamples'),4);
    gl.uniform1f(post('retention'),0);
    gl.uniform1f(post('presetRetention'),0);
    gl.uniform3f(post('grain'),0,0,0);
    gl.viewport(0,0,81,81);
    const rgba = new Float32Array(81*81*4);
    const at = (x,y) => rgba[4*((40+y)*81+40+x)];
    for (let layer=0;layer<=3;layer+=.5) {
        gl.uniform1f(post('softness'),(2.1+layer)/6);
        gl.drawArrays(gl.TRIANGLES,0,3);
        gl.readPixels(0,0,81,81,gl.RGBA,gl.FLOAT,rgba);
        const energy = rgba.reduce((sum,c,i) => i%4===0 ? sum+c : sum, 0);
        if (Math.abs(energy-81) > 1 || Math.abs(at(5,0)-at(3,4)) > .045*at(0,0))
            throw Error('Canyon light changed shape or energy on cone '+layer);
    }
}

// The Volcano 01 trail samples a different row, while Volcano 03 keeps
// the same pixel. Measure the horizontal residual after half a second.
function checkCanyonGrain(gl, post, floatTarget, bindCones) {
    const size = 128, rows = 48, red = .375;
    const flat = floatTarget(1, [red,0,0,1]), covered = floatTarget(1, [0,1,0,1]);
    const history = [0,1].map(() => floatTarget(size, [red,0,0,1]));
    const strip = new Float32Array(size * rows * 4);
    bindCones(Array(4).fill(flat.texture));
    gl.bindTexture(gl.TEXTURE_2D, flat.texture);
    gl.activeTexture(gl.TEXTURE2);
    gl.bindTexture(gl.TEXTURE_2D, covered.texture);
    gl.activeTexture(gl.TEXTURE1);
    gl.viewport(0,0,size,size);
    gl.uniform1i(post('nativeResolution'), false);
    gl.uniform1i(post('focusSamples'), 4);
    gl.uniform1f(post('softness'), .4);
    gl.uniform3f(post('skyColour'), 0,0,0);
    for (const [preset, scale, reference] of [[.8,.95,.79], [.84,1,.84]]) {
        gl.uniform1f(post('presetRetention'), preset);
        gl.uniform1f(post('presetMinScale'), scale);
        for (const hz of [30,60,90,120,144]) {
            gl.uniformMatrix2fv(post('feedbackTransform'), false, [1,0,0,scale ** (60/hz)]);
            for (let frame=0; frame<=hz/2; frame++) {
                gl.bindTexture(gl.TEXTURE_2D, history[1-(frame&1)].texture);
                gl.bindFramebuffer(gl.FRAMEBUFFER, history[frame&1].framebuffer);
                gl.uniform1f(post('retention'), frame ? preset ** (60/hz) : 0);
                const seed = Math.imul(Math.floor(frame*60/hz), 0x9e3779b9);
                gl.uniform3f(post('grain'), seed >>> 25, (seed >>> 16) & 127, 1);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
            }
            gl.readPixels(0,0,size,rows,gl.RGBA,gl.FLOAT,strip);
            let energy = 0;
            for (let y=0; y<rows; y++) for (let x=1; x<size-1; x++) {
                const i = 4*(size*y+x);
                energy += (strip[i] - .5*(strip[i-4]+strip[i+4])) ** 2;
            }
            const rms = 255 * Math.sqrt(energy / (rows*(size-2)));
            if (!(Math.abs(rms - reference) < .09))
                throw Error('Canyon grain drift at ' + hz + ' Hz, scale ' + scale + ': ' + rms);
        }
    }
    // A soft reflection in otherwise uniform sky must not pick up lens grain.
    gl.activeTexture(gl.TEXTURE0);
    const reflection = floatTarget(1, [.75,0,0,1]), sky = floatTarget(1, [0,0,0,1]);
    bindCones([flat.texture, flat.texture, flat.texture, reflection.texture]);
    gl.bindTexture(gl.TEXTURE_2D, flat.texture);
    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D, flat.texture);
    gl.activeTexture(gl.TEXTURE2);
    gl.bindTexture(gl.TEXTURE_2D, sky.texture);
    gl.uniform3f(post('skyColour'), red,0,0);
    gl.uniform4f(post('skyTransform'), 1,0,0,1);
    gl.bindFramebuffer(gl.FRAMEBUFFER, history[0].framebuffer);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    gl.readPixels(0,0,size,rows,gl.RGBA,gl.FLOAT,strip);
    if (!(strip[0] > red) || strip.some((value, i) => i % 4 === 0 && value !== strip[0]))
        throw Error('Canyon lost its sky reflection or added grain to clear sky');
    gl.uniform3f(post('grain'), 0,0,0);
    gl.activeTexture(gl.TEXTURE0);
}
