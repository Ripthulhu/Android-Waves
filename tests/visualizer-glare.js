function checkVisualizerGlare(gl, program, target, vertex, downShader, sumShader, copyShader,
                              blurShader, gaiaSeedShader, gaiaVertex, gaiaComposeShader, addonSumShader) {
    const draw = (dest, width, height) => {
        gl.bindFramebuffer(gl.FRAMEBUFFER, dest.framebuffer);
        gl.viewport(0, 0, width, height);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
    };
    const bind = (unit, image) => {
        gl.activeTexture(gl.TEXTURE0 + unit);
        gl.bindTexture(gl.TEXTURE_2D, image.texture);
    };
    const make = (width, height, format) => {
        const image = target(width, height, format);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        return image;
    };
    const blurLevels = (levels, format) => {
        const blur = program(vertex, blurShader);
        for (const {image, width, height} of levels) {
            const row = make(width, height, format);
            bind(0, image);
            gl.uniform2f(blur('uStep'), 1 / width, 0);
            draw(row, width, height);
            bind(0, row);
            gl.uniform2f(blur('uStep'), 0, 1 / height);
            draw(image, width, height);
        }
    };
    // A dimmed Gaia shot keeps its halo in proportion. A negative threshold still leaves black space black.
    const gaiaSeed = program(vertex, gaiaSeedShader);
    const colour = make(1, 1, gl.RGBA16F), mask = make(1, 1, gl.RGBA16F);
    const fixedMask = make(1, 1, gl.RGB10_A2);
    for (const [level, gain, threshold, expected] of [[0, 1, -.35, 0], [.4, 1, .55, 0],
            [.5, 1, .05, .025], [1, 1, .55, .1125], [.25, .25, .55, .028125]]) {
        gl.bindFramebuffer(gl.FRAMEBUFFER, colour.framebuffer);
        gl.clearBufferfv(gl.COLOR, 0, [level, level, level, 0]);
        bind(0, colour);
        gl.uniform1i(gaiaSeed('uGaia'), 1);
        gl.uniform1i(gaiaSeed('uHorizontal'), 1);
        gl.uniform1f(gaiaSeed('uFootprint'), 1);
        gl.uniform1f(gaiaSeed('uWhite'), gain);
        gl.uniform1f(gaiaSeed('uThreshold'), threshold);
        draw(mask, 1, 1);
        const rgba = new Float32Array(4);
        gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.FLOAT, rgba);
        if (Math.abs(rgba[0] - expected) > .0001) throw Error('Gaia glare seed changed: ' + rgba);
    }
    // At 10 bits a just-above-threshold Earth highlight still has two codes of brightness.
    gl.bindFramebuffer(gl.FRAMEBUFFER, colour.framebuffer);
    gl.clearBufferfv(gl.COLOR, 0, [.5,.5,.5,0]);
    bind(0,colour);
    gl.uniform1f(gaiaSeed('uWhite'),1);
    gl.uniform1f(gaiaSeed('uThreshold'),.234375);
    gl.uniform1i(gaiaSeed('uFixedPoint'),1);
    draw(fixedMask,1,1);
    const dim = new Uint32Array(1);
    gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_INT_2_10_10_10_REV,dim);
    if ((dim[0] & 1023) !== 2) throw Error('Gaia lost a dim Earth highlight at 10 bits');
    // Reveal a 4×2 solar patch a column at a time. Even the coarsest level must see the visible fraction.
    const seedProgram = gl.getParameter(gl.CURRENT_PROGRAM);
    program(vertex, copyShader);
    const copyProgram = gl.getParameter(gl.CURRENT_PROGRAM);
    for (const format of [gl.RGB10_A2, gl.RGBA16F]) {
        const fixed = format === gl.RGB10_A2;
        const sky = make(8,4,fixed ? gl.RGBA8 : gl.RGBA16F), strip = make(2,4,format);
        const fine = make(2,2,format);
        for (const visible of [0,1,2,3,4]) {
            gl.bindFramebuffer(gl.FRAMEBUFFER, sky.framebuffer);
            gl.clearBufferfv(gl.COLOR,0,[0,0,0,0]);
            gl.enable(gl.SCISSOR_TEST);
            gl.scissor(2,1,visible,2);
            gl.clearBufferfv(gl.COLOR,0,[1,.6,.4,1]);
            gl.disable(gl.SCISSOR_TEST);
            gl.useProgram(seedProgram);
            bind(0,sky);
            gl.uniform1i(gaiaSeed('uHorizontal'),1);
            gl.uniform1i(gaiaSeed('uFixedPoint'),fixed);
            gl.uniform1f(gaiaSeed('uWhite'),1);
            gl.uniform1f(gaiaSeed('uFootprint'),4);
            draw(strip,2,4);
            bind(0,strip);
            gl.uniform1i(gaiaSeed('uHorizontal'),0);
            gl.uniform1f(gaiaSeed('uFootprint'),2);
            draw(fine,2,2);
            gl.useProgram(copyProgram);
            bind(0,fine);
            draw(mask,1,1);
            const rgba = new Float32Array(4);
            gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,rgba);
            // The fixed target caps the peak while preserving the disc's colour.
            const solarGain = fixed ? 1 : 3.8;
            for (const [ch,light] of [1,.6,.4].entries()) {
                const expected = visible * 2 / (8 * 4) * solarGain * light;
                if (Math.abs(rgba[ch]-expected) > .002)
                    throw Error('Gaia eclipse lost light or colour at coarse scale: '+rgba);
            }
        }
    }
    const compose = program(gaiaVertex, gaiaComposeShader);
    const rim = make(3, 1, gl.RGBA16F);
    const composite = make(3, 1, gl.RGBA16F);
    const sunAngle = Math.asin(.25) + .005;
    gl.uniform3f(compose('uEyeDirection'), 0, 0, 1);
    gl.uniform3f(compose('uForward'), 0, Math.sin(sunAngle), -Math.cos(sunAngle));
    gl.uniform3f(compose('uCameraUp'), 0, 1, 0);
    gl.uniform3f(compose('uProjection'), .012, .012, .012);
    gl.uniform2f(compose('uSunAngles'), -Math.PI / 2, sunAngle);
    for (const gain of [1, .25]) {
        bind(1, rim);
        gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 3, 1, gl.RGBA, gl.FLOAT,
            new Float32Array([0, 0, 0, 0, .6*gain, .3*gain, .1*gain, .31, gain, gain, gain, 1]));
        gl.bindFramebuffer(gl.FRAMEBUFFER, mask.framebuffer);
        gl.clearBufferfv(gl.COLOR, 0, [gain, gain, gain, 1]);
        bind(0, mask);
        gl.uniform1i(compose('uScene'), 1);
        gl.uniform1f(compose('uWhite'), gain);
        gl.uniform1f(compose('uDistance'), 4);
        draw(composite, 3, 1);
        const rgba = new Float32Array(12);
        gl.readPixels(0, 0, 3, 1, gl.RGBA, gl.FLOAT, rgba);
        // A white halo hides the coloured rim while the disc still exceeds white.
        if ([0, 1, 2, 4, 5, 6].some(i => Math.abs(rgba[i] - gain) > .001)
                || Math.abs(rgba[8] - 2*gain) > .001)
            throw Error('Gaia glare left a visible rim or lost the disc: '+rgba);
        gl.uniform1f(compose('uDistance'), 9);
        draw(composite, 3, 1);
        gl.readPixels(0, 0, 3, 1, gl.RGBA, gl.FLOAT, rgba);
        if (Math.abs(rgba[4] - 1.6*gain) > .001 || Math.abs(rgba[6] - 1.1*gain) > .001)
            throw Error('Gaia glare washed out the rim after the sun moved away: '+rgba);
        if (gain === 1) {
            gl.uniform1i(compose('uFixedPoint'), 1);
            draw(composite, 3, 1);
            gl.readPixels(0, 0, 3, 1, gl.RGBA, gl.FLOAT, rgba);
            if (Math.abs(rgba[4]-1) > .002 || Math.abs(rgba[5]-1.3/1.6) > .002
                    || Math.abs(rgba[6]-1.1/1.6) > .002)
                throw Error('Gaia fixed-point composition clipped the rim colour: '+rgba);
            gl.uniform1i(compose('uFixedPoint'), 0);
        }
    }
    // Roll the camera so the samples fall above the rim, at the disc, and over the globe.
    gl.uniform1i(compose('uHdr'), 1);
    gl.uniform1f(compose('uWhite'), 1);
    gl.uniform1f(compose('uDistance'), 4);
    gl.uniform3f(compose('uCameraUp'), 1, 0, 0);
    gl.uniform3f(compose('uProjection'), .045, .012, .045);
    bind(1, rim);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 3, 1, gl.RGBA, gl.FLOAT,
        new Float32Array([0, 0, 0, 0, 1.4, 1.4, 1.4, 1, 0, 0, 0, 0]));
    gl.bindFramebuffer(gl.FRAMEBUFFER, mask.framebuffer);
    gl.clearBufferfv(gl.COLOR, 0, [1.4, 1.4, 1.4, 1]);
    bind(0, mask);
    draw(composite, 3, 1);
    const sunrise = new Float32Array(12);
    gl.readPixels(0, 0, 3, 1, gl.RGBA, gl.FLOAT, sunrise);
    if (!(sunrise[0] > sunrise[1] && sunrise[1] > sunrise[2]
            && sunrise[8] < .85*sunrise[0] && sunrise[4] > 2))
        throw Error('Gaia HDR sunrise lost its warm halo, horizon falloff or bright disc: '+sunrise);
    gl.uniform1f(compose('uDistance'), 9);
    bind(1, rim);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 1, 0, 1, 1, gl.RGBA, gl.FLOAT,
        new Float32Array([1.4, 1.3, 1.2, 1]));
    gl.bindFramebuffer(gl.FRAMEBUFFER, mask.framebuffer);
    gl.clearBufferfv(gl.COLOR, 0, [1.4, 1.2, 1.0, 1]);
    bind(0, mask);
    draw(composite, 3, 1);
    gl.readPixels(0, 0, 3, 1, gl.RGBA, gl.FLOAT, sunrise);
    if (Math.abs(sunrise[4]-sunrise[5]-.1) > .003 || Math.abs(sunrise[5]-sunrise[6]-.1) > .003)
        throw Error('Gaia HDR glare tinted the exposed solar core: '+sunrise);

    // The old glare ceiling flattened every sample above diffuse white.
    const addonSum = program(vertex, addonSumShader);
    bind(0, rim);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 3, 1, gl.RGBA, gl.FLOAT,
        new Float32Array([1.1, .95, .7, 1, 1.4, 1.1, .8, 1, 1.8, 1.4, .9, 1]));
    gl.uniform1i(addonSum('uCount'), 1);
    gl.uniform1f(addonSum('uWeight[0]'), 1);
    gl.uniform1f(addonSum('uGaiaWhite'), 1);
    const halo = new Float32Array(12);
    draw(composite, 3, 1);
    gl.readPixels(0, 0, 3, 1, gl.RGBA, gl.FLOAT, halo);
    if ([0, 4, 8].some(i => halo[i] !== 1)) throw Error('Gaia SDR halo exceeded white: '+halo);
    gl.uniform1i(addonSum('uGaiaHdr'), 1);
    draw(composite, 3, 1);
    gl.readPixels(0, 0, 3, 1, gl.RGBA, gl.FLOAT, halo);
    if (!(1 < halo[0] && halo[0] + .1 < halo[4] && halo[4] + .1 < halo[8]))
        throw Error('Gaia HDR halo flattened above white: '+halo);

    // A bright texel in a coarse level must fade smoothly across its cell boundary.
    const coarse = make(5, 1, gl.RGBA16F);
    const strip = make(41, 1, gl.RGBA16F);
    bind(0, coarse);
    const pointSource = new Float32Array(20);
    pointSource[8] = .8;
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 5, 1, gl.RGBA, gl.FLOAT, pointSource);
    const checkHalo = name => {
        draw(strip, 41, 1);
        const samples = new Float32Array(12);
        gl.readPixels(19, 0, 3, 1, gl.RGBA, gl.FLOAT, samples);
        if (samples[4] < .45 || samples[4] - samples[0] > .03 || Math.abs(samples[0] - samples[8]) > .002)
            throw Error(name+' coarse halo has a visible change of slope: '+samples);
    };
    gl.uniform1i(addonSum('uGaiaHdr'), 0);
    checkHalo('Gaia');
    gl.uniform1f(addonSum('uGaiaWhite'), 0);
    checkHalo('Add-on');
    const waveSum = program(vertex, sumShader);
    gl.uniform1fv(waveSum('uWeight[0]'), new Float32Array([1, 0, 0, 0, 0, 0]));
    checkHalo('Purple Wave');
    const homeHalo = program(vertex, downShader);
    gl.uniform1f(homeHalo('uGain'), 1);
    checkHalo('Home');
    // A bright brush backdrop stays unchanged when the music drives the glow.
    gl.useProgram(seedProgram);
    gl.uniform1i(gaiaSeed('uGaia'), 0);
    gl.uniform1i(gaiaSeed('uBrushesOnly'), 1);
    gl.uniform1i(gaiaSeed('uHorizontal'), 1);
    gl.uniform1f(gaiaSeed('uFootprint'), 1);
    gl.uniform1f(gaiaSeed('uWhite'), 1);
    gl.uniform1f(gaiaSeed('uThreshold'), .183333);
    for (const coverage of [0, .6, 1]) {
        gl.bindFramebuffer(gl.FRAMEBUFFER, colour.framebuffer);
        gl.clearBufferfv(gl.COLOR, 0, [.68, .49, .42, coverage]);
        bind(0, colour);
        draw(mask, 1, 1);
        const rgba = new Float32Array(4);
        gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.FLOAT, rgba);
        if (Math.abs(rgba[0] - coverage*(.68-.183333)) > .001) throw Error('Brush glare coverage changed: '+rgba);
    }
    gl.disable(gl.BLEND);
    gl.activeTexture(gl.TEXTURE0);
    // Move slender crests and single-pixel glints through integer and fractional reduction footprints.
    const extract = program(vertex, downShader);
    for (const [width,height,rows] of [[3072,48,2], [1440,180,16], [1439,177,16]]) {
        const sw = Math.ceil(width/4), sh = Math.ceil(height/4);
        // A 50% Home frame can reuse the larger allocation left by Purple Wave.
        // Bright padding makes any sample outside the current viewport visible.
        const capacity = width === 3072 ? 1 : 2;
        const stripe = make(width,height,gl.RGBA8), seed = make(capacity*sw,capacity*sh,gl.RGBA16F);
        gl.bindFramebuffer(gl.FRAMEBUFFER,seed.framebuffer);
        gl.clearBufferfv(gl.COLOR,0,[1,1,1,1]);
        const small = make(128,rows,gl.RGBA16F);
        const area = (width/128) * (height/rows);
        for (const knee of [[.08,.32],[.38,.68]]) for (let offset=0; offset<48; offset++) {
            const glint = offset >= 24;
            gl.bindFramebuffer(gl.FRAMEBUFFER,stripe.framebuffer);
            gl.clearBufferfv(gl.COLOR,0,[.04,.04,.04,1]);
            gl.enable(gl.SCISSOR_TEST);
            gl.scissor(1200 + offset % 24, glint ? offset % 17 : 0, glint ? 1 : 2, glint ? 1 : height);
            gl.clearBufferfv(gl.COLOR,0,[1,1,1,1]);
            gl.disable(gl.SCISSOR_TEST);
            bind(0,stripe);
            gl.uniform2f(extract('uKnee'),...knee);
            gl.uniform1i(extract('uSparseWave'),knee[0] < .1);
            gl.uniform2i(extract('uSeedSize'),sw,sh);
            draw(seed,sw,sh);
            gl.bindFramebuffer(gl.FRAMEBUFFER,small.framebuffer);
            bind(0,seed);
            gl.uniform2i(extract('uSeedSize'),0,0);
            gl.uniform2f(extract('uBoxSize'),sw/128,sh/rows);
            draw(small,128,rows);
            gl.uniform2f(extract('uBoxSize'),0,0);
            const values = new Float32Array(128*rows*4);
            gl.readPixels(0,0,128,rows,gl.RGBA,gl.FLOAT,values);
            let energy=0;
            for (let i=0; i<values.length; i+=4) energy+=values[i];
            const ideal = (glint ? 1 : 2 * height) / area;
            if (Math.abs(energy - ideal) > ideal * .012)
                throw Error('Moving highlight changed wave glow energy: ' + energy + ' expected ' + ideal);
        }
    }
    // Move a glint across the odd-sized levels used on a tall phone.
    for (const [width, reduced] of [[57,14], [57,28], [51,25], [25,12], [3,1]]) {
        const row = make(width,1,gl.RGBA16F), small = make(reduced,1,gl.RGBA16F);
        const values = new Float32Array(reduced*4);
        gl.uniform2f(extract('uBoxSize'),width/reduced,1);
        for (let x=0; x<width; x++) {
            gl.bindFramebuffer(gl.FRAMEBUFFER,row.framebuffer);
            gl.clearBufferfv(gl.COLOR,0,[0,0,0,1]);
            gl.enable(gl.SCISSOR_TEST);
            gl.scissor(x,0,1,1);
            gl.clearBufferfv(gl.COLOR,0,[1,1,1,1]);
            gl.disable(gl.SCISSOR_TEST);
            bind(0,row);
            draw(small,reduced,1);
            gl.readPixels(0,0,reduced,1,gl.RGBA,gl.FLOAT,values);
            let energy=0;
            for (let i=0; i<values.length; i+=4) energy+=values[i];
            if (Math.abs(energy*width/reduced - 1) > .012)
                throw Error('Uneven glare reduction '+width+' to '+reduced+' at '+x);
        }
    }
    // Purple's bright backdrop continues outside the wave band. Allow one filter footprint at its edge.
    const stripe = make(64,48,gl.RGBA8), seed = make(16,12,gl.RGBA16F);
    gl.bindFramebuffer(gl.FRAMEBUFFER, stripe.framebuffer);
    gl.clearBufferfv(gl.COLOR, 0, [0,0,0,1]);
    gl.enable(gl.SCISSOR_TEST);
    gl.scissor(0,0,64,8);
    gl.clearBufferfv(gl.COLOR, 0, [.8,.4,.2,1]);
    for (const row of [11,24]) {
        gl.scissor(0,row,64,1);
        gl.clearBufferfv(gl.COLOR, 0, [1,1,1,1]);
    }
    gl.disable(gl.SCISSOR_TEST);
    bind(0, stripe);
    gl.uniform2f(extract('uWaveBand'), .25,.75);
    gl.uniform2i(extract('uSeedSize'), 16,12);
    draw(seed,16,12);
    for (const [row, expected] of [[0,.8], [2,.25], [6,.25], [11,0]]) {
        const light = new Float32Array(4);
        gl.readPixels(8,row,1,1,gl.RGBA,gl.FLOAT,light);
        if (Math.abs(light[0] - expected) > .001)
            throw Error('Wave band lost backdrop or crest at row '+row+': '+light[0]);
    }
    // With the same band, Home skips the backdrop read and retains the one-footprint margin.
    gl.uniform1i(extract('uSparseWave'), 1);
    draw(seed,16,12);
    for (const [row, expected] of [[0,0], [2,.25], [6,.25], [11,0]]) {
        const light = new Float32Array(4);
        gl.readPixels(8,row,1,1,gl.RGBA,gl.FLOAT,light);
        if (Math.abs(light[0] - expected) > .001) throw Error('Home bloom outside its ribbon at row '+row);
    }
    const size = 17, middle = size >> 1;
    const impulse = make(size, size, gl.RGBA16F);
    gl.clearBufferfv(gl.COLOR, 0, [0, 0, 0, 1]);
    gl.enable(gl.SCISSOR_TEST);
    gl.scissor(middle, middle, 1, 1);
    gl.clearBufferfv(gl.COLOR, 0, [1, 1, 1, 1]);
    gl.disable(gl.SCISSOR_TEST);
    blurLevels([{image: impulse, width: size, height: size}], gl.RGBA16F);
    const blurred = new Float32Array(size * size * 4);
    gl.readPixels(0, 0, size, size, gl.RGBA, gl.FLOAT, blurred);
    const at = (x, y, ch) => blurred[4 * (y * size + x) + ch];
    for (let ch = 0; ch < 3; ch++) {
        let energy = 0;
        for (let y = 0; y < size; y++) {
            for (let x = 0; x < size; x++) energy += at(x, y, ch);
        }
        if (Math.abs(1 - energy) > .003) throw Error('Purple Wave blur changed the impulse energy: ' + energy);
        if (Math.abs(at(middle + 3, middle, ch) - at(middle, middle + 3, ch)) > .0001) {
            throw Error('Purple Wave blur is uneven across its two axes');
        }
    }
    if (at(middle + 5, middle, 0) > .0001 || at(middle + 5, middle, 2) < .002) {
        throw Error('Purple Wave blur lost the wider blue halo');
    }
    for (const halfFloat of [false, true]) {
        const width = halfFloat ? 96 : 192, height = halfFloat ? 192 : 96;
        const format = halfFloat ? gl.RGBA16F : gl.RGBA8;
        const scene = make(width, height, format);
        gl.clearBufferfv(gl.COLOR, 0, [.15, .15, .15, .75]);
        gl.enable(gl.SCISSOR_TEST);
        gl.scissor(width / 2 - 8, height / 2 - 8, 16, 16);
        gl.clearBufferfv(gl.COLOR, 0, [halfFloat ? 1.5 : .9, .72, .5, .75]);
        gl.disable(gl.SCISSOR_TEST);

        const down = program(vertex, downShader);
        const levels = [];
        const count = 6;
        for (let i = 0; i < count; i++) {
            const w = Math.max(1, width >> (i + 2));
            const h = Math.max(1, height >> (i + 2));
            const image = make(w, h, format);
            if (i) gl.uniform2f(down('uBoxSize'), levels[i-1].width / w, levels[i-1].height / h);
            gl.uniform2f(down('uKnee'), .38, .68);
            gl.uniform2i(down('uSeedSize'), i ? 0 : w, i ? 0 : h);
            bind(0, i ? levels[i - 1].image : scene);
            draw(image, w, h);
            levels.push({image, width: w, height: h});
        }
        blurLevels(levels, format);
        const combined = make(width / 2, height / 2, format);
        const sum = program(vertex, sumShader);
        gl.uniform1iv(sum('uLevels[0]'), Int32Array.from({length: count}, (_, i) => i));
        gl.uniform1fv(sum('uWeight[0]'), Float32Array.from({length: count}, () => .25 / count));
        for (let i = 0; i < count; i++) bind(i, levels[i].image);
        draw(combined, width / 2, height / 2);

        program(vertex, copyShader);
        bind(0, combined);
        gl.enable(gl.BLEND);
        gl.blendFuncSeparate(gl.ONE, gl.ONE, gl.ZERO, gl.ONE);
        draw(scene, width, height);
        gl.disable(gl.BLEND);
        const pixel = (x, y) => {
            const rgba = halfFloat ? new Float32Array(4) : new Uint8Array(4);
            gl.readPixels(x,y,1,1,gl.RGBA,halfFloat ? gl.FLOAT : gl.UNSIGNED_BYTE,rgba);
            return halfFloat ? rgba : Array.from(rgba, value => value / 255);
        };
        const halo = pixel(width / 2 + 10, height / 2);
        const centre = pixel(width / 2, height / 2);
        if (halo[0] <= .155 || halo[0] >= centre[0] || Math.abs(halo[3] - .75) > .005
                || centre[0] <= (halfFloat ? 1.5 : .9)) {
            throw Error('Visualizer glare lost its reflected light or changed scene alpha: ' + halo + ' ' + centre);
        }
    }
}
