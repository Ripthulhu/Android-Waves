function checkVisualizerGlare(gl, program, target, vertex, downShader, sumShader, copyShader, blurShader) {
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
    gl.disable(gl.BLEND);
    gl.activeTexture(gl.TEXTURE0);
    // Move slender crests and single-pixel glints through integer and fractional reduction footprints.
    const extract = program(vertex, downShader);
    for (const [width,height,rows] of [[3072,48,2], [1440,180,16], [1439,177,16]]) {
        const sw = Math.ceil(width/4), sh = Math.ceil(height/4);
        const stripe = make(width,height,gl.RGBA8), seed = make(sw,sh,gl.RGBA16F);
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
            gl.uniform1f(extract('uGain'),1);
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
    for (const earth of [false, true]) {
        const width = earth ? 96 : 192, height = earth ? 192 : 96;
        const halfFloat = earth;
        const format = halfFloat ? gl.RGBA16F : gl.RGBA8;
        const scene = make(width, height, format);
        gl.clearBufferfv(gl.COLOR, 0, [.15, .15, .15, .75]);
        gl.enable(gl.SCISSOR_TEST);
        gl.scissor(width / 2 - 8, height / 2 - 8, 16, 16);
        gl.clearBufferfv(gl.COLOR, 0, [halfFloat ? 1.5 : .9, .72, .5, .75]);
        gl.disable(gl.SCISSOR_TEST);

        const down = program(vertex, downShader);
        const levels = [];
        const count = earth ? 8 : 6;
        for (let i = 0; i < count; i++) {
            const w = Math.max(1, width >> (earth ? i : i + 2));
            const h = Math.max(1, height >> (earth ? i : i + 2));
            const image = make(w, h, format);
            gl.uniform2f(down('uStep'), .33 / w, .33 / h);
            gl.uniform2f(down('uKnee'), earth ? .62 : .38, earth ? .92 : .68);
            gl.uniform2i(down('uSeedSize'), i ? 0 : w, i ? 0 : h);
            gl.uniform1f(down('uGain'), 1);
            bind(0, i ? levels[i - 1].image : scene);
            draw(image, w, h);
            levels.push({image, width: w, height: h});
        }
        if (!earth) blurLevels(levels, format);
        const combined = make(width / 2, height / 2, format);
        const sum = program(vertex, sumShader);
        gl.uniform1iv(sum('uLevels[0]'), Int32Array.from({length: 8}, (_, i) => i));
        gl.uniform1fv(sum('uWeight[0]'), Float32Array.from({length: 8}, () => .25 / count));
        gl.uniform1i(sum('uWide'), earth);
        for (let i = 0; i < 8; i++) bind(i, levels[Math.min(i, count - 1)].image);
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
