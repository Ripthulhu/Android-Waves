// Per-layer coverage and poses measured from the Allseeing 01 RPCS3 draw commands.
function checkAllseeingShapes(gl, effect, target, shapes) {
    const width = 480, height = 270;
    gl.activeTexture(gl.TEXTURE0);
    target(width, height);
    gl.viewport(0, 0, width, height);
    gl.disable(gl.DEPTH_TEST);
    gl.disable(gl.CULL_FACE);
    gl.bindVertexArray(null);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.R8, 512, 384, 0, gl.RED, gl.UNSIGNED_BYTE,
        Uint8Array.from(atob(shapes), c => c.charCodeAt(0)));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.uniform2f(effect('uSize'), width, height);
    gl.uniform1i(effect('uShapePass'), 1);
    gl.uniform1f(effect('uOpacity'), 1);
    gl.uniform1f(effect('uLight'), 1);
    gl.uniform2fv(effect('uTurn[0]'), [-.91502,-.91503, -.59468,-.83005, 3.10952,-3.17366,
        -1.55423,-1.55423, -1.50589,-2.83366, .82829,.82828]);
    gl.enable(gl.BLEND);
    gl.blendFuncSeparate(gl.ONE, gl.ONE_MINUS_SRC_ALPHA, gl.ZERO, gl.ONE);
    gl.clearColor(0, 0, 0, 1);
    const pixels = new Uint8Array(width*height*4);
    function coverage(instances) {
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, instances);
        gl.readPixels(0, 0, width, height, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
        let sum = 0;
        for (let n = 0; n < pixels.length; n += 4) sum += pixels[n];
        return sum/(255*width*height);
    }
    const stock = [.07113, .23464, .22123, .10124, .02737, .20187];
    for (let layer = 0; layer < stock.length; layer++) {
        const inks = new Float32Array(14*4);
        inks.fill(1, (layer+1)*4, (layer+2)*4);
        gl.uniform4fv(effect('uPalette[0]'), inks);
        const ratio = coverage(516)/stock[layer];
        if (Math.abs(ratio-1) > .065) throw Error('Allseeing layer '+layer+' stock area ratio '+ratio);
    }
    const outer = new Float32Array(14*4);
    outer.fill(1, 13*4);
    gl.uniform4fv(effect('uPalette[0]'), outer);
    gl.uniform1i(effect('uMarks'), 2);
    gl.uniform2f(effect('uBassAccent'), -.28204, 1);
    if (Math.abs(coverage(256)-.35379) > .01) throw Error('Allseeing lost the outer bass ornaments');
    gl.uniform2f(effect('uBassAccent'), -.28204, 0);
    if (coverage(256) !== 0) throw Error('Allseeing drew bass ornaments in silence');
}

// Four distinctive Modular 01 bars in the 1280 x 720 RPCS3 screenshot.
function checkModularPlacement(gl, effect, target) {
    const width = 320, height = 180;
    target(width, height);
    gl.viewport(0, 0, width, height);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    const homes = [[358,-287.5],[-347,-189.5],[-100,6.5],[-740,202.5]];
    const bars = homes.flatMap(([x,y]) => [x,y,15,15, 15,15,3,0, 0,0,0,0]);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA32F, 3, 4, 0, gl.RGBA, gl.FLOAT, new Float32Array(bars));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    gl.uniform2f(effect('uSize'), width, height);
    gl.uniform1i(effect('uMarks'), 1);
    gl.uniform1f(effect('uOpacity'), 1);
    gl.uniform4f(effect('uInk'), 1, 1, 1, 1);
    gl.uniform1f(effect('uLight'), 1);
    gl.disable(gl.BLEND);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 4);
    const pixel = new Uint8Array(4);
    for (const [x,y] of [[229,77],[92,96],[140,134],[16,172]]) {
        gl.readPixels(x, height-1-y, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, pixel);
        if (pixel[0] < 160) throw Error('Modular bar missed its stock position at '+x+', '+y);
    }
    gl.enable(gl.BLEND);
    gl.blendFuncSeparate(gl.ONE, gl.ONE_MINUS_SRC_ALPHA, gl.ZERO, gl.ONE);
    gl.clearColor(.5, .5, .5, 1);
    gl.uniform4f(effect('uInk'), 0, 0, 0, 1);
    // Equal foreground and background dimming preserves the coverage of a black bar.
    for (const [light, opacity, expected] of [[.5,1,0],[.125,.25,96]]) {
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.uniform1f(effect('uLight'), light);
        gl.uniform1f(effect('uOpacity'), opacity);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 4);
        gl.readPixels(229, height-1-77, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, pixel);
        if (Math.abs(pixel[0]-expected) > 2) throw Error('Pattern fade changed ink coverage: '+pixel[0]);
    }
}

// Exercise the production shader interfaces with a birth on either side of a preset change.
function checkAddonScenes(gl, program, target, shaders, allseeingShapes) {
    function effect(vertex, fragment) { return program(shaders[vertex], shaders[fragment]); }
    checkAllseeingShapes(gl, effect('allseeing.vert', 'patternStroke.frag'), target, allseeingShapes);
    checkModularPlacement(gl, effect('modular.vert', 'patternStroke.frag'), target);
    checkAlienCell(gl, effect('alienCells.vert', 'alienCells.frag'), target);
    checkWideFibre(gl, effect('fibre.vert', 'fibre.frag'), target);
    checkConsciousPaint(gl, effect, target);
    const ray = effect('odysseyStrip.vert', 'odysseyStrip.frag');
    const size = 128;
    gl.activeTexture(gl.TEXTURE0);
    target(size, size);
    gl.viewport(0, 0, size, size);
    gl.disable(gl.BLEND);
    gl.disable(gl.DEPTH_TEST);
    gl.disable(gl.CULL_FACE);
    gl.bindVertexArray(null);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGBA32F, 3, 1);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    gl.uniform1i(ray('uEvents'), 0);
    gl.uniform2f(ray('uSize'), size, size);
    gl.uniform3i(ray('uGrid'), 1, 1, 1);
    gl.uniform3f(ray('uCamera'), 0, 0, 1);
    gl.uniform4f(ray('uPose'), 0, .09, 1, 1);
    gl.uniform3f(ray('uDepth'), .65, 0, 1);
    gl.uniform1f(ray('uFade'), 2);
    gl.uniform1f(ray('uLight'), 1);
    gl.uniform1f(ray('uOpacity'), 1);
    gl.uniform3fv(ray('uBirth[0]'), [1,0,0, 0,1,0, 0,0,0, 0,0,0, 0,0,0]);
    gl.uniform4f(ray('uExit'), 0, 0, 1, .001);
    const pixels = new Uint8Array(size * size * 4);
    const totals = [];
    for (const preset of [0, 1]) {
        const birth = new Float32Array([preset * 65536 + 15,1,0,.6, .12,0,1,0, 0,0,0,0]);
        gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 3, 1, gl.RGBA, gl.FLOAT, birth);
        gl.clearColor(0, 0, 0, 1);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 1);
        gl.readPixels(0, 0, size, size, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
        const sum = [0, 0, 0];
        for (let i = 0; i < pixels.length; i += 4)
            for (let c = 0; c < 3; c++) sum[c] += pixels[i+c];
        if (sum[preset] < 1500 || sum[1-preset] || sum[2])
            throw Error('Odyssey strip lost its birth colour for preset '+(preset + 1)+': '+sum);
        totals.push(sum[preset]);
    }
    if (totals[0] !== totals[1]) throw Error('Preset change moved an existing Odyssey strip');
    function height(warp, amplitude) {
        gl.uniform1i(ray('uWarp'), warp);
        gl.uniform4f(ray('uShape'), Math.PI / 2, amplitude, 0, warp === 2 ? .294444 : 0);
        gl.uniform3f(ray('uCellBlend'), .194444, 5, 0);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 1);
        gl.readPixels(0, 0, size, size, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
        let energy = 0, moment = 0;
        for (let i = 0; i < size*size; i++) {
            const light = pixels[4*i+1];
            energy += light;
            moment += Math.floor(i/size)*light;
        }
        return moment / energy;
    }
    const still = height(0, 0);
    const wave = height(1, .026417);
    const quietCells = height(2, .0001), triggeredCells = height(2, .015467);
    if (!(wave > still+2 && Math.abs(quietCells-still) < .5 && triggeredCells > quietCells+2))
        throw Error('Odyssey vertex deformation lost its music response: '+[still, wave, quietCells, triggeredCells]);

    // A ray runs through the near plane. The exit colour must survive at visible depths.
    gl.uniform1i(ray('uWarp'), 0);
    gl.uniform4f(ray('uPose'), 0, .02, 1, 1);
    gl.uniform3f(ray('uDepth'), .395, .28, 1);
    gl.uniform1f(ray('uFade'), .3);
    gl.uniform4f(ray('uExit'), 0, 0, 1, .2);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 3, 1, gl.RGBA, gl.FLOAT,
        new Float32Array([0,1,0,.27, .01,0,1,0, 0,0,0,0]));
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 1);
    const crossing = new Uint8Array(4);
    gl.readPixels(size/2, 90, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, crossing);
    // With straight colour interpolated to this depth, 35% remains red before opacity.
    if (crossing[2] < 25 || crossing[2] > 80 || Math.abs(crossing[0]/crossing[3] - .35) > .025)
        throw Error('Odyssey distorted the colour fade at the near plane: '+crossing);

    // The RPCS3 scene uses source-over even for black strips over Odyssey 03's grey sky.
    gl.uniform3fv(ray('uBirth[0]'), new Float32Array(15));
    gl.uniform4f(ray('uExit'), 0, 0, 0, .2);
    gl.clearColor(.28, .28, .28, 1);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.enable(gl.BLEND);
    gl.blendFuncSeparate(gl.ONE, gl.ONE_MINUS_SRC_ALPHA, gl.ZERO, gl.ONE);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 1);
    gl.readPixels(size/2, 90, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, crossing);
    if (crossing[0] >= 64) throw Error('Odyssey dark strip no longer covers its background: '+crossing);

    gl.uniform1f(ray('uOpacity'), 0);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 1);
    gl.readPixels(size/2, 90, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, crossing);
    if (crossing[0] !== 71) throw Error('Faded Odyssey strips leave a shadow: '+crossing);

    const shade = effect('odysseyShade.vert','odysseyShade.frag');
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texStorage2D(gl.TEXTURE_2D, 1, gl.R16F, 128, 128);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.uniform2f(shade('uSize'), 1920, 1080);
    gl.uniform1f(shade('uRadius'), 276.388885);
    gl.clearColor(1, 1, 1, 1);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 256);
    gl.readPixels(0,0,size,size,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
    const middle = pixels[4*(size*(size/2) + size/2)], edge = pixels[4*(size+size/2)];
    if (middle !== 255 || edge < 95 || edge > 117)
        throw Error('Odyssey shade no longer feathers towards the edges: '+[middle,edge]);
    gl.uniform2f(shade('uSize'), 2400, 1080);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 512);
    gl.readPixels(size/2,1,1,1,gl.RGBA,gl.UNSIGNED_BYTE,crossing);
    if (Math.abs(crossing[0] - edge) > 1) throw Error('Wide Odyssey changed the vertical reach of its shade');
    gl.uniform2f(shade('uSize'), 6400, 1080);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 512);
    gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,crossing);
    if (crossing[0] > 1) throw Error('Ultrawide Odyssey exposed a bright corner beyond its shade');
    gl.disable(gl.BLEND);
}

function checkAlienCell(gl, cell, target) {
    target(960,540);
    gl.viewport(0,0,960,540);
    gl.disable(gl.BLEND);
    gl.disable(gl.DEPTH_TEST);
    gl.disable(gl.CULL_FACE);
    gl.bindVertexArray(null);
    gl.vertexAttrib2f(0,-300,0);
    gl.vertexAttrib2f(2,60,60);
    gl.vertexAttrib1f(3,0);
    const palette = new Float32Array(21*4);
    palette[1] = .6;
    palette[6*4] = palette[6*4+3] = 1;
    palette[18*4+2] = 1;
    palette[20*4+1] = palette[20*4+3] = 1;
    gl.uniform4fv(cell('uPalette[0]'),palette);
    gl.uniform2f(cell('uSize'),960,540);
    gl.uniform3f(cell('uLight'),1,1,1);
    gl.uniform4f(cell('uSpread'),0,1,0,0);
    gl.uniform4f(cell('uDotRadii'),3,3,3,3);
    function sample(left,x,y) {
        gl.vertexAttrib2f(1,left,60);
        gl.clearColor(0,0,0,1);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArrays(gl.TRIANGLES,0,6);
        const sample = new Uint8Array(4);
        gl.readPixels(x,y,1,1,gl.RGBA,gl.UNSIGNED_BYTE,sample);
        return sample;
    }
    if (sample(-60,330,285)[0] < 250 || sample(-160,330,285)[0] !== 0)
        throw Error('Alien Contact ink must recede when its corner leaves the instrument mask');
    const wire = sample(-60,330,299)[1], mark = sample(-160,329,270)[2];
    if (wire < 20 || mark < 150)
        throw Error('Alien Contact lost its outline or independently masked site mark: '+[wire,mark]);
    gl.uniform3f(cell('uLight'),.5,.5,1);
    const dim = sample(-60,330,285);
    gl.uniform3f(cell('uLight'),.5,.5,0);
    const hidden = sample(-60,330,285);
    if (Math.abs(dim[0]-128)>1 || hidden[0] !== 0 || Math.abs(hidden[1]-77)>1)
        throw Error('Alien Contact gains must dim its ink and reveal its preset background');
    target(1200,540);
    gl.viewport(0,0,1200,540);
    gl.uniform2f(cell('uSize'),1200,540);
    gl.uniform3f(cell('uLight'),1,1,1);
    if (sample(-60,450,285)[0] < 250) throw Error('Wide Alien Contact moved its center cell');
    palette[6] = .75;
    gl.uniform4fv(cell('uPalette[0]'),palette);
    gl.vertexAttrib2f(0,1060,0);
    if (sample(-60,1130,285)[2] < 180) throw Error('Wide Alien Contact lost its outer cells');
}

function checkWideFibre(gl, fibre, target) {
    const width = 400, height = 180, extra = 16;
    target(width,height);
    gl.viewport(0,0,width,height);
    gl.disable(gl.BLEND);
    gl.bindVertexArray(null);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
    gl.texStorage2D(gl.TEXTURE_2D,1,gl.R8,1,1);
    const params = new Float32Array(44);
    params.set([1,1,1,1],12); // single white strand
    params[20] = 24;
    params[24] = params[28] = params[35] = params[36] = 1;
    params[33] = 240;
    gl.uniform4fv(fibre('uParams[0]'),params);
    gl.uniform2f(fibre('uSize'),width,height);
    gl.uniform1i(fibre('uCount'),1);
    gl.uniform1i(fibre('uExtraPoints'),extra);
    gl.uniform1f(fibre('uLight'),1);
    gl.uniform1f(fibre('uOpacity'),1);
    gl.clearColor(0,0,0,1);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArrays(gl.TRIANGLE_STRIP,0,256+4*extra);
    const pixel = new Uint8Array(4);
    for (const x of [3,width/2,width-4]) {
        gl.readPixels(x,130,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
        if (pixel[0] < 250) throw Error('Wide Fibre lost the strand at its native height at x='+x);
    }
}

function checkConsciousPaint(gl, effect, target) {
    const width = 256, height = 144;
    gl.activeTexture(gl.TEXTURE0);
    const ink = target(width,height), frame = target(width,height);
    gl.bindFramebuffer(gl.FRAMEBUFFER,ink.framebuffer);
    gl.viewport(0,0,width,height);
    gl.bindVertexArray(null);
    gl.disable(gl.DEPTH_TEST); gl.disable(gl.CULL_FACE);
    gl.clearColor(0,0,0,0); gl.clear(gl.COLOR_BUFFER_BIT);
    gl.enable(gl.BLEND);
    gl.blendEquation(gl.FUNC_ADD); gl.blendFunc(gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
    const brush = effect('consciousTrail.vert','consciousTrail.frag');
    gl.uniform2f(brush('uSize'),width,height);
    gl.vertexAttrib2f(1,4,1.5);
    function stamp(x,red,blue) {
        gl.vertexAttrib4f(0,x,0,0,1);
        gl.vertexAttrib4f(2,red,0,blue,0);
        gl.drawArrays(gl.TRIANGLE_STRIP,0,4);
    }
    function sample(x,y) {
        const p = new Uint8Array(4);
        gl.readPixels(x,y,1,1,gl.RGBA,gl.UNSIGNED_BYTE,p);
        return Array.from(p);
    }
    stamp(-240,1,0);
    const mark = sample(96,76);
    if (Math.abs(mark[0]-128)>1 || Math.abs(mark[3]-128)>1)
        throw Error('Conscious Thought lost its brush heading or captured half-opacity: '+mark);
    stamp(240,0,1);
    if (sample(96,76).join() !== mark.join() || sample(160,76)[2] < 120)
        throw Error('The old mark must keep its pigment when the flock moves');
    stamp(-240,0,1);
    const over = sample(96,76);
    if (Math.abs(over[0]-64)>1 || Math.abs(over[2]-128)>1 || Math.abs(over[3]-192)>1)
        throw Error('Conscious Thought brush overlap: '+over);
    gl.disable(gl.BLEND);
    gl.bindFramebuffer(gl.FRAMEBUFFER,frame.framebuffer);
    gl.bindTexture(gl.TEXTURE_2D,ink.texture);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR);
    const canvas = effect('fullscreenVertex.vert','consciousCanvas.frag');
    gl.uniform1i(canvas('uPaint'),0);
    function present(background,light,opacity) {
        gl.uniform3f(canvas('uBackground'),0,background,0);
        gl.uniform2f(canvas('uLight'),light,opacity);
        gl.drawArrays(gl.TRIANGLES,0,3);
        return sample(96,76);
    }
    const full = present(1,1,1), half = present(.5,.5,1), hidden = present(.5,0,0);
    for (let c=0;c<3;c++) if (Math.abs(half[c]-.5*full[c])>1)
        throw Error('Conscious Thought paint changed when the whole scene dimmed');
    if (Math.abs(hidden[1]-128)>1 || hidden[0]+hidden[2]+hidden[3] !== 0)
        throw Error('Faded Conscious Thought obscured its background: '+hidden);
    if (present(1,1,1).join() !== full.join()) throw Error('Brightness change wiped Conscious Thought paint');
}
