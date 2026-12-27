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
    function coverage(instances, vertices = 4, primitive = gl.TRIANGLE_STRIP) {
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(primitive, 0, vertices, instances);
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
        const area = coverage(516), ratio = area/stock[layer];
        if (Math.abs(ratio-1) > .065) throw Error('Allseeing layer '+layer+' stock area ratio '+ratio);
        if (layer === 0 || layer === 4) {
            const rest = pixels.slice();
            function kick(x,y,z,direct=0) {
                gl.uniform3f(effect('uKick'),x,y,z);
                gl.uniform3f(effect('uAudio'),direct,0,0);
                const next = coverage(516);
                let changed = 0;
                for (let n=0; n<rest.length; n+=4) if (Math.abs(rest[n]-pixels[n])>40) changed++;
                return {area:next, changed};
            }
            if (layer === 0) {
                if (kick(1,0,0).changed || kick(0,0,0,1).area >= area)
                    throw Error('Allseeing k02 must respond only to direct K0 on the first kick channel');
                if (kick(0,1,0).changed < 500 || kick(0,0,1).area < 2*area)
                    throw Error('Allseeing k02 lost independent K5 grid or K7 width');
            } else if (kick(0,1,1,1).changed || kick(1,0,0).area <= area) {
                throw Error('Allseeing k01 must use only the filtered kick');
            }
            gl.uniform3f(effect('uKick'),0,0,0);
            gl.uniform3f(effect('uAudio'),0,0,0);
        }
    }
    const outer = new Float32Array(14*4);
    outer.fill(1, 13*4);
    gl.uniform4fv(effect('uPalette[0]'), outer);
    gl.uniform1i(effect('uMarks'), 2);
    gl.uniform2f(effect('uBassAccent'), -.28204, 1);
    if (Math.abs(coverage(256)-.35379) > .01) throw Error('Allseeing lost the outer bass ornaments');
    gl.uniform2f(effect('uBassAccent'), -.28204, 0);
    if (coverage(256) !== 0) throw Error('Allseeing drew bass ornaments in silence');

    gl.uniform1i(effect('uShapePass'), 0);
    gl.uniform1i(effect('uMarks'), 1);
    const dots = new Float32Array(14*4);
    dots.fill(1, 7*4, 9*4);
    dots.fill(1, 10*4, 12*4);
    gl.uniform4fv(effect('uPalette[0]'), dots);
    gl.uniform4fv(effect('uJumpPhase[0]'), Float32Array.from({length:128}, (_,i) => (i*.071)%1));
    gl.viewport(0,0,height,height);
    gl.uniform2f(effect('uSize'), height, height);
    const square = coverage(248);
    if (square < .001) throw Error('Allseeing clipped both outer rings on a square');
    gl.uniform3f(effect('uDotResponse'), 1,0,0);
    if (coverage(248) < 3*square) throw Error('Allseeing S1 did not enlarge the dots');
    gl.uniform3f(effect('uDotResponse'), 0,1,0);
    if (coverage(248) >= square) throw Error('Allseeing S5 did not tint the dots');
    gl.uniform3f(effect('uDotResponse'), 0,0,0);
    const inner = coverage(128), unsnapped = pixels.slice();
    gl.uniform3f(effect('uDotResponse'), 0,0,1);
    const snapped = coverage(128,39,gl.TRIANGLE_FAN);
    if (snapped < .5*inner || !pixels.some((v,i) => Math.abs(v-unsnapped[i]) > 50))
        throw Error('Allseeing S6 did not snap the inner dots');
    gl.uniform1i(effect('uFirstMark'), 128);
    if (coverage(120) < 1.1*(square-inner)) throw Error('Allseeing S6 did not stretch the outer dots');

    // A single H5 outline, isolated from the remaining moving centres.
    gl.viewport(0,0,width,height);
    gl.uniform2f(effect('uSize'), width, height);
    gl.uniform1i(effect('uMarks'), 3);
    gl.uniform1i(effect('uBallVariant'), 1);
    gl.uniform1f(effect('uBallOpacity'), .66);
    const centres = new Float32Array(128).fill(2000);
    centres[0] = centres[1] = 0;
    gl.uniform4fv(effect('uBallXY[0]'), centres);
    const outline = coverage(126,72)*width*height;
    if (outline < 35 || outline > 100 || pixels[4*((height/2)*width + width/2)])
        throw Error('Allseeing H5 lost its hollow 3.18-unit stroke');

    // At the recorded orientation the S0 loops cover 28.66% of a 16:9 frame.
    // Exercise different wobble phases within the same coverage tolerance.
    gl.uniform1i(effect('uMarks'), 4);
    for (const [variant, swatch] of [5,7,13,7,13].entries()) {
        const ink = new Float32Array(14*4);
        ink.fill(1, swatch*4, swatch*4 + 4);
        gl.uniform4fv(effect('uPalette[0]'), ink);
        gl.uniform1i(effect('uBallVariant'), variant);
        gl.uniform4f(effect('uSnare'), 1.99849,-.28,variant * 2 * Math.PI / 5,1);
        const area = coverage(27,338);
        if (Math.abs(area - .2866) > .025 || pixels[4*((height/2)*width + width/2)])
            throw Error('Allseeing S0 ring changed on variant '+(variant+1));
    }
    gl.uniform4f(effect('uSnare'), 1.99849,-.28,0,0);
    if (coverage(27,338) !== 0) throw Error('Allseeing drew snare loops in silence');
}

// Four distinctive Modular 01 bars in the 1280 x 720 RPCS3 screenshot.
function checkModularPlacement(gl, effect, target, layout) {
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

    // Test the actual parked endpoints, including the caps of fully extended bars.
    const data = new Float32Array(Uint8Array.from(atob(layout), c => c.charCodeAt(0)).buffer);
    const count = data.length/12;
    // Give each bar the latest possible merge point. The host can only move
    // this earlier to keep an entire group together (see ModularMotionCheck).
    for (let i=0; i<data.length; i+=12) {
        const side = i + (data[i+8] > 0 ? 2 : 3);
        data[i+10] = Math.abs(data[i]+data[i+8])-Math.max(data[side],data[side+2]);
    }
    gl.disable(gl.BLEND);
    gl.clearColor(0,0,0,1);
    gl.uniform4f(effect('uInk'),1,1,1,1);
    gl.uniform1f(effect('uLight'),1);
    gl.uniform1f(effect('uOpacity'),1);
    const reference = [];
    for (const [w,h] of [[512,288],[756,288],[1536,288],[288,756],[288,288]]) {
        target(w,h);
        gl.viewport(0,0,w,h);
        gl.uniform2f(effect('uSize'),w,h);
        gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
        gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA32F,3,count,0,gl.RGBA,gl.FLOAT,data);
        gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.NEAREST);
        for (const [step,entry] of [0,.125,.5,1].entries()) {
            gl.uniform4fv(effect('uEntry[0]'),new Float32Array(128).fill(entry));
            gl.uniform3f(effect('uChannels'),1,1,1);
            gl.clear(gl.COLOR_BUFFER_BIT);
            gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,4,count);
            const readWidth = entry === 0 ? w : 512;
            const frame = new Uint8Array(readWidth*h*4);
            gl.readPixels((w-readWidth)/2,0,readWidth,h,gl.RGBA,gl.UNSIGNED_BYTE,frame);
            if (entry === 0) {
                if (frame.some((value, i) => i%4 === 0 && value)) throw Error('Modular exposed parked bars at '+w+'x'+h);
                if (w === h) {
                    // Even the first kick group, far left in the original layout, must be visible.
                    const groups = new Float32Array(128);
                    groups[45] = 1;
                    gl.uniform4fv(effect('uEntry[0]'),groups);
                    gl.uniform3f(effect('uChannels'),0,0,0);
                    gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,4,149);
                    gl.readPixels(0,0,w,h,gl.RGBA,gl.UNSIGNED_BYTE,frame);
                    if (!frame.some((value,i) => i%4 === 0 && value > 128))
                        throw Error('Modular cropped the only playing group on a square display');
                    break;
                }
                if (h > w) break;
            } else if (w === 512) {
                reference[step] = frame;
            } else {
                let delta = 0;
                for (let i=0;i<frame.length;i+=4) delta += Math.abs(frame[i]-reference[step][i]);
                if (delta > 255*10) throw Error('Wide Modular changed centre motion at entry '+entry+' by '+delta/255+' pixels');
            }
        }
    }

    // At full input both bars stretch. Attaching the cable shortens only the
    // two facing ends, and the same anchors must still draw a continuous cable.
    target(512,288);
    gl.viewport(0,0,512,288);
    gl.uniform2f(effect('uSize'),512,288);
    gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
    const pair = [-200,200].flatMap(x => [x,-224,15,15,150,70,0,0,0,0,0,0]);
    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA32F,3,2,0,gl.RGBA,gl.FLOAT,new Float32Array(pair));
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.NEAREST);
    gl.uniform3f(effect('uChannels'),1,1,1);
    gl.uniform4f(effect('uContacts[0]'),0,1,1,1);
    const lit = (x,y=144) => {
        gl.readPixels(x,y,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
        return pixel[0] > 128;
    };
    for (const connected of [0,1]) {
        gl.uniform1i(effect('uActive'),connected);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,4,2);
        if (!lit(164) || !lit(330) || lit(206) !== !connected || lit(292) !== !connected)
            throw Error('Modular patch suppression affected the wrong side');
    }
    gl.uniform2i(effect('uEnds[0]'),0,1);
    gl.uniform2f(effect('uTips[0]'),0,1);
    gl.uniform1i(effect('uMarks'),0);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,128,1);
    for (let x=194; x<=318; x++) if (!lit(x)) throw Error('Modular cable detached at '+x);

    // Recorded pair 510 → 577 spans 300 by 588 units. The signed tangent
    // is -990.164 at both centres, putting the quarter point at (-639.70,-587.625).
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,3,2,gl.RGBA,gl.FLOAT,
        new Float32Array([...data.slice(510*12,511*12), ...data.slice(577*12,578*12)]));
    gl.uniform4fv(effect('uEntry[0]'),new Float32Array(128).fill(1));
    gl.uniform3f(effect('uChannels'),0,0,0);
    for (const first of [0,1]) {
        gl.uniform2i(effect('uEnds[0]'),first,1-first);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,128,1);
        if (!lit(58,256) || !lit(51,131) || lit(74,256))
            throw Error('Modular cable missed the recorded quarter points from end '+first);
    }

    // Both departing bars cross the arrival X during retraction. At t=.75
    // the cable stays 59.0625 units to the same side of the arrival point.
    gl.uniform2i(effect('uEnds[0]'),0,1);
    gl.uniform2f(effect('uTips[0]'),.672,1);
    for (const [from,to,x,y] of [[169,198,349,114],[470,447,54,173]]) {
        const a = data.slice(12*from,12*from+12), b = data.slice(12*to,12*to+12);
        gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,3,2,gl.RGBA,gl.FLOAT,new Float32Array([...a,...b]));
        const entry = new Float32Array(128).fill(1);
        for (const offset of [-.25,.25]) {
            entry[a[7]] = 1 - (b[0] - a[0] + offset)/a[8];
            gl.uniform4fv(effect('uEntry[0]'),entry);
            gl.clear(gl.COLOR_BUFFER_BIT);
            gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,128,1);
            if (!lit(x,y)) throw Error('Modular cable flipped as bar '+from+' passed '+to);
        }
    }
}

// Exercise the production shader interfaces with a birth on either side of a preset change.
function checkAddonScenes(gl, program, target, shaders, allseeingShapes, modularLayout) {
    function effect(vertex, fragment) { return program(shaders[vertex], shaders[fragment]); }
    checkAllseeingShapes(gl, effect('allseeing.vert', 'patternStroke.frag'), target, allseeingShapes);
    checkModularPlacement(gl, effect('modular.vert', 'patternStroke.frag'), target, modularLayout);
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
    // The host supplies pitch/roll coefficients and a focal length in pixels.
    const setRoll = roll => gl.uniform4f(ray('uCamera'),1,0,Math.cos(roll),Math.sin(roll));
    setRoll(0);
    gl.uniform1f(ray('uFocal'),.5*size/Math.tan(.5));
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
    checkOdysseyBirths(gl, ray, setRoll);

    const shade = effect('odysseyShade.vert','odysseyShade.frag');
    gl.enable(gl.BLEND);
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
    checkOdysseyDistortion(gl, effect('odysseyDistort.vert', 'sceneBlend.frag'), target);
}

function checkOdysseyBirths(gl, ray, setRoll) {
    gl.disable(gl.BLEND);
    gl.clearColor(0,0,0,1);
    gl.uniform1f(ray('uOpacity'), 1);
    gl.uniform4f(ray('uPose'), 0,.09,1,1);
    gl.uniform3f(ray('uDepth'), .75,.15,0);
    gl.uniform1f(ray('uFade'), 5);
    gl.uniform3fv(ray('uBirth[0]'), [1,0,0, 0,1,0, 0,0,0, 0,0,0, 0,0,0]);
    function draw(record) {
        gl.texSubImage2D(gl.TEXTURE_2D, 0,0,0,3,1, gl.RGBA, gl.FLOAT, new Float32Array(record));
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0,4,1);
    }
    function read(x,y) {
        const pixel = new Uint8Array(4);
        gl.readPixels(x,y,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
        return pixel;
    }
    // One record must suffice for a complete ribbon, even on the first update.
    gl.uniform1i(ray('uKind'), 2);
    draw([0,.8,0,0, .05,0,.3,1, 0,0,0,0]);
    if (read(64,84)[0] < 160 || read(64,97)[0] < 160) throw Error('Incomplete Odyssey ribbon birth');
    gl.uniform1f(ray('uPart'), .5);
    gl.uniform4f(ray('uTip'), 0,0,1,.3);
    gl.uniform4f(ray('uTipBirth'), 0,.8,.05,1);
    draw([0,0,0,0, 0,0,0,0, 0,0,0,0]);
    if (read(64,84)[1] || read(64,97)[1] < 160) throw Error('Odyssey preview lost its next birth');

    // Simulate a ring overwrite halfway through one pulse column.
    gl.uniform1i(ray('uKind'), 1);
    gl.uniform3i(ray('uGrid'), 1,2,1);
    gl.uniform3f(ray('uDepth'), .35,0,0);
    const pulse = [0,1,0,.2, .5,0,1,0, 0,1,0,0];
    draw(pulse);
    if (read(80,89)[0] < 200) throw Error('Missing first Odyssey pulse strip');
    gl.uniform1i(ray('uSkip'), 1);
    draw(pulse);
    if (read(80,89)[0] || read(46,89)[0] < 200) throw Error('Odyssey discarded the wrong partial batch');

    // At depth .385 the near shoulder spans x=9..58 at y=91. The tip ends at y=94.
    gl.uniform1i(ray('uSkip'), 0);
    gl.uniform3i(ray('uGrid'), 1,1,1);
    gl.uniform4f(ray('uPose'), -.1,.09,1,1);
    draw([0,1,0,.2, .4,0,1,0, 0,1,0,.35]);
    if (read(14,91)[0] < 200 || read(40,98)[0]) throw Error('Odyssey pulse lost its projected shoulders');

    // Variations 2 and 5 roll the local X axis, leaving the layer origin fixed.
    // At depth .5 the two centres project from (.10,.13) and (.14,.09).
    gl.uniform1i(ray('uKind'),0);
    gl.uniform1f(ray('uCenterX'),.04);
    gl.uniform4f(ray('uPose'),.10,.09,1,1);
    gl.uniform3f(ray('uDepth'),.5,0,0);
    for (const [roll,x,y] of [[Math.PI/2,87,94],[Math.PI,96,85]]) {
        setRoll(roll);
        draw([0,1,0,.3, .04,0,1,0, 0,0,0,0]);
        if (read(x,y)[0] < 200) throw Error('Odyssey rolled the origin or reversed local X at '+roll);
    }
    // This tip crosses the near plane. Interpolate colour and opacity between
    // the two taper shoulders at depths -.36 and .24, sampling z = .08842.
    setRoll(0);
    gl.uniform1f(ray('uCenterX'),0);
    gl.uniform4f(ray('uPose'),0,.02,1,1);
    gl.uniform3f(ray('uDepth'),0,.06,0);
    gl.uniform4f(ray('uExit'),0,0,1,.03);
    draw([0,1,0,1.2, .01,0,1,0, 0,0,0,.5]);
    const shoulder = read(64,90);
    if ([136,0,46,181].some((value,c) => Math.abs(shoulder[c]-value)>3))
        throw Error('Odyssey lost its tapered colour through the near plane: '+shoulder);
}

function checkOdysseyDistortion(gl, warp, target) {
    const source = target(256,256);
    const ramp = new Uint8Array(256*256*4);
    for (let i=0; i<65536; i++) ramp.set([i&255, i>>8, 255, 255],4*i);
    gl.texSubImage2D(gl.TEXTURE_2D, 0,0,0,256,256, gl.RGBA, gl.UNSIGNED_BYTE, ramp);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    const pixel = new Uint8Array(4);
    for (const [w,h,sideways] of [[512,288,0],[512,288,1],[1536,288,0],[288,640,0]]) {
        target(w,h);
        gl.viewport(0,0,w,h);
        gl.bindTexture(gl.TEXTURE_2D, source.texture);
        gl.uniform2f(warp('uExtent'), w*9/16/Math.min(w,h),h/Math.min(w,h));
        gl.uniform1i(warp('uSideways'),sideways);
        gl.clearColor(0,0,0,1);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,130,64);
        for (const [x,y] of [[0,0],[w-1,h-1],[0,h-1],[w-1,0]]) {
            gl.readPixels(x,y,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
            if (pixel[2] !== 255) throw Error('Odyssey distortion left a corner exposed');
        }
        if (w<h) continue;
        // In the 1920x1080 capture (1440,540) moves to x=1488 and (960,810) to y=862.
        gl.readPixels(w/2+141,h/2,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
        const x = sideways ? 64 : 128;
        if (Math.abs(pixel[0] - (127.5+x*256/w)) > 2) throw Error('Odyssey horizontal distortion: '+pixel);
        gl.readPixels(w/2,230,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel);
        if (Math.abs(pixel[1] - (sideways ? 204 : 192)) > 2) throw Error('Odyssey vertical distortion: '+pixel);
    }
}

function checkAlienCell(gl, cell, target) {
    target(960,540);
    gl.viewport(0,0,960,540);
    gl.disable(gl.BLEND);
    gl.disable(gl.DEPTH_TEST);
    gl.disable(gl.CULL_FACE);
    gl.bindVertexArray(null);
    gl.vertexAttrib2f(0,-300,0);
    gl.vertexAttrib2f(2,60,-60);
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
        gl.vertexAttrib2f(1,left,-60);
        gl.clearColor(0,0,0,1);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArrays(gl.TRIANGLES,0,6);
        const sample = new Uint8Array(4);
        gl.readPixels(x,y,1,1,gl.RGBA,gl.UNSIGNED_BYTE,sample);
        return sample;
    }
    if (sample(-60,360,285)[0] < 250 || sample(-160,360,285)[0] !== 0)
        throw Error('Alien Contact ink must recede when its corner leaves the instrument mask');
    gl.vertexAttrib4f(3,0,1,0,1);
    palette[7*4+2] = palette[7*4+3] = 1;
    gl.uniform4fv(cell('uPalette[0]'),palette);
    if (sample(-60,360,285)[2] < 250) throw Error('Alien Contact ignored the endpoint swatch');
    gl.vertexAttrib4f(3,0,1,0,.5);
    const transition = sample(-60,360,285);
    if ([0,2].some(c => Math.abs(transition[c]-128)>1))
        throw Error('Alien Contact snapped to the next swatch: '+transition);
    gl.vertexAttrib4f(3,0,0,0,1);
    palette[7*4+2] = palette[7*4+3] = 0;
    gl.uniform4fv(cell('uPalette[0]'),palette);
    const wire = sample(-60,360,293)[1], mark = sample(-160,359,270)[2];
    if (wire < 20 || mark < 150)
        throw Error('Alien Contact lost its outline or independently masked site mark: '+[wire,mark]);
    // At 0.4 screen pixels per unit use a four-unit radius so all four
    // centre pixels resolve the full floor(.05*255) opacity.
    gl.uniform4f(cell('uSlowInk'),0,0,1,.05);
    gl.uniform4f(cell('uDotRadii'),4,4,4,4);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP,6,4,1);
    const disk = new Uint8Array(4);
    gl.readPixels(360,270,1,1,gl.RGBA,gl.UNSIGNED_BYTE,disk);
    if (disk[2] < 250 || disk[3] !== 12) throw Error('Alien Contact lost its faint background disk: '+disk);
    // A worker position near the left band at positive Y lands below the centre.
    gl.vertexAttrib2f(0,-800,475);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP,6,4,1);
    gl.readPixels(160,80,1,1,gl.RGBA,gl.UNSIGNED_BYTE,disk);
    if (disk[2] < 250 || disk[3] !== 12) throw Error('Alien Contact camera missed its left band: '+disk);
    gl.uniform4f(cell('uSlowInk'),152/255,128/255,129/255,.3);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArraysInstanced(gl.TRIANGLE_STRIP,6,4,1);
    gl.readPixels(160,80,1,1,gl.RGBA,gl.UNSIGNED_BYTE,disk);
    if (disk.some((c,i) => c !== [152,128,129,76][i]))
        throw Error('Alien Contact 5 lost its brighter background disk: '+disk);
    gl.vertexAttrib2f(0,-300,0);
    gl.uniform4f(cell('uDotRadii'),3,3,3,3);
    gl.uniform3f(cell('uLight'),.5,.5,1);
    const dim = sample(-60,360,285);
    gl.uniform3f(cell('uLight'),.5,.5,0);
    const hidden = sample(-60,360,285);
    if (Math.abs(dim[0]-128)>1 || hidden[0] !== 0 || Math.abs(hidden[1]-77)>1)
        throw Error('Alien Contact gains must dim its ink and reveal its preset background');
    target(1200,540);
    gl.viewport(0,0,1200,540);
    gl.uniform2f(cell('uSize'),1200,540);
    gl.uniform3f(cell('uLight'),1,1,1);
    if (sample(-60,480,285)[0] < 250) throw Error('Wide Alien Contact moved its center cell');
    palette[6] = .75;
    gl.uniform4fv(cell('uPalette[0]'),palette);
    gl.vertexAttrib2f(0,1060,0);
    if (sample(-60,1024,285)[2] < 180) throw Error('Wide Alien Contact lost its outer cells');
    // A clipped triangle can end well outside the viewport. Its visible part still needs ground ink.
    for (const width of [1418,2880]) {
        target(width,540);
        gl.viewport(0,0,width,540);
        gl.uniform2f(cell('uSize'),width,540);
        for (const sign of [-1,1]) {
            gl.vertexAttrib2f(0,sign*1100,0);
            gl.vertexAttrib2f(2,sign*(width/.8+20-1100),-800);
            if (sample(sign*(width/.8+20-1100),width/2+sign*(width/2-5),330)[2] < 180)
                throw Error('Alien Contact exposed a ground edge at width '+width);
        }
    }

    // At 960 output units the separate radial strip lies between its two colour stops.
    target(960,540);
    gl.viewport(0,0,960,540);
    gl.uniform2f(cell('uSize'),960,540);
    gl.vertexAttrib2f(0,1190,0);
    gl.vertexAttrib2f(2,60,-60);
    palette.set([124/255,50/255,49/255,1],4);
    palette.set([40/255,36/255,5/255,141/255],19*4);
    gl.uniform4fv(cell('uPalette[0]'),palette);
    const shade = sample(-60,959,284);
    if ([119,55,51].some((v,c)=>Math.abs(shade[c]-v)>1)) throw Error('Alien Contact radial shade: '+shade);

    // Zoom the viewport by 1.25 for an isolated two-pixel-per-worker-unit
    // crop. Keep the two-pixel line setting independent of cell projection.
    target(360,168);
    gl.viewport(-510,-1198,2700,2700);
    gl.uniform2f(cell('uSize'),2160,2160);
    gl.vertexAttrib2f(0,-300,60);
    gl.vertexAttrib2f(1,-60,0);
    gl.vertexAttrib2f(2,60,-120);
    gl.clear(gl.COLOR_BUFFER_BIT);
    gl.drawArrays(gl.TRIANGLES,0,6);
    const diagonal = new Uint8Array(4);
    gl.readPixels(241,151,1,1,gl.RGBA,gl.UNSIGNED_BYTE,diagonal);
    // The sample lies sqrt(2) pixels inside the 45-degree edge of a two-pixel stroke.
    if (Math.abs(diagonal[1] - 255*(1.5-Math.SQRT2)) > 5)
        throw Error('Alien Contact diagonal outline changed width: '+diagonal);

    // Two corners trade places as the farthest from (-300,500). A subpixel
    // change in their distances must not move the ink to the other side.
    gl.vertexAttrib2f(0,-250,0);
    gl.vertexAttrib2f(2,-50,60);
    function inkCentre(offset) {
        const tipY = Math.sqrt(500**2+50**2-110**2)-500+offset;
        gl.vertexAttrib2f(1,-160,-tipY);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.drawArrays(gl.TRIANGLES,0,6);
        const pixels = new Uint8Array(360*168*4);
        gl.readPixels(0,0,360,168,gl.RGBA,gl.UNSIGNED_BYTE,pixels);
        let count = 0, x = 0;
        for (let i=0; i<pixels.length; i+=4) {
            if (pixels[i] < 128) continue;
            count++;
            x += (i/4)%360;
        }
        // The outer corner is 30 units into a 50-unit feather. Allow for the
        // green outline and blue marks replacing some of the red fill.
        const area = 2*(160*60+50*tipY)*(1-(30/50)**2);
        if (count < .9*area || count > 1.01*area) throw Error('Alien Contact changed ink area: '+count);
        return x/count;
    }
    if (Math.abs(inkCentre(-.25)-inkCentre(.25)) > 2)
        throw Error('Alien Contact ink jumped as its corners crossed');
}

function checkWideFibre(gl, fibre, target) {
    const width = 400, height = 180, extra = 16;
    target(width,height);
    gl.viewport(0,0,width,height);
    gl.disable(gl.BLEND);
    gl.bindVertexArray(null);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
    gl.texStorage2D(gl.TEXTURE_2D,1,gl.RGBA32F,128,128);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.NEAREST);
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
    // Member 30 is the first grid-controlled brush. With the same ink and
    // heading it reaches this pixel only when its grid expands in silence.
    gl.vertexAttrib4f(0,20,0,0,1);
    gl.vertexAttrib2f(1,4,4);
    gl.vertexAttrib4f(2,1,0,0,1);
    for (const spacing of [.01,.2]) {
        gl.vertexAttrib2f(6,spacing,.08);
        gl.drawArraysInstanced(gl.TRIANGLE_STRIP,0,4,31);
        const red = sample(122,72)[0];
        if (spacing === .01 ? red !== 0 : Math.abs(red-128)>1)
            throw Error('Conscious Thought lost the independent grid spacing at '+spacing+': '+red);
    }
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
