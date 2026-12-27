// Volcano 03 keeps 84% of its history at 60 Hz. A soft ridge and clear sky both
// receive a current reflection, but only the ridge carries it into the next draw.
function checkCanyonFeedback(gl, post, floatTarget, bindCones) {
    const preset = .84, red = .375;
    const ridge = floatTarget(1, [red,0,0,1]), sky = floatTarget(1, [0,0,0,1]);
    const mask = floatTarget(1, [.7,0,0,1]);
    const history = [floatTarget(1, [0,0,0,1]), floatTarget(1, [0,0,0,1])];
    gl.viewport(0,0,1,1);
    gl.uniform1f(post('presetRetention'),preset);
    gl.uniform1f(post('presetMinScale'),1);
    gl.uniform4f(post('skyTransform'),1,0,0,1);
    gl.uniformMatrix2fv(post('feedbackTransform'),false,[1,0,0,1]);
    gl.uniform1i(post('focusSamples'),4);
    gl.uniform1f(post('softness'),.1);
    gl.uniform3f(post('skyColour'),0,0,0);
    gl.activeTexture(gl.TEXTURE2);
    gl.bindTexture(gl.TEXTURE_2D,mask.texture);
    const pixel = new Float32Array(4);
    const gain = .75 * preset * red;
    const glow = gain / (1 + gain * 255 / 4);
    for (const body of [ridge,sky]) {
        bindCones([body.texture,body.texture,body.texture,ridge.texture]);
        gl.bindTexture(gl.TEXTURE_2D,body.texture);
        gl.activeTexture(gl.TEXTURE1);
        for (const hz of [30,60,90,120,144]) {
            // Start without history, then draw one second using the previous result each time.
            for (let frame=0; frame<=hz; frame++) {
                gl.bindTexture(gl.TEXTURE_2D,history[1-(frame&1)].texture);
                gl.bindFramebuffer(gl.FRAMEBUFFER,history[frame&1].framebuffer);
                gl.uniform1f(post('retention'),frame===0 ? 0 : preset ** (60/hz));
                gl.drawArrays(gl.TRIANGLES,0,3);
                if (frame!==0 && frame!==hz) continue;
                gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,pixel);
                const ticks = frame===0 ? 1 : 61;
                const expected = body===sky ? glow : red + glow * (1 - preset ** ticks) / (1 - preset);
                if (!(Math.abs(pixel[0]-expected) < 1/255))
                    throw Error('Canyon reflection at '+hz+' Hz, frame '+frame+': '+pixel[0]+' vs '+expected);
            }
        }
    }
    gl.activeTexture(gl.TEXTURE0);
    // Encode the previous UV in red and green. Two identical 120 Hz draws should
    // sample the 60 Hz position in packet 4001 at the centre of pixel (3,0).
    const half = floatTarget(32,[0,0,0,1]), result = floatTarget(4,[0,0,0,1]);
    const ramp = floatTarget(32,[0,0,0,1]), uv = new Float32Array(32*32*4);
    for (let y=0; y<32; y++) for (let x=0; x<32; x++)
        uv.set([(x+.5)/32,(y+.5)/32,.5,1],(y*32+x)*4);
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,32,32,gl.RGBA,gl.FLOAT,uv);
    gl.bindTexture(gl.TEXTURE_2D,ridge.texture);
    gl.uniform1i(post('nativeResolution'),false);
    gl.uniform1i(post('focusSamples'),1);
    gl.uniform1f(post('presetRetention'),.41578946);
    gl.uniform1f(post('presetMinScale'),.78720933);
    gl.uniform1f(post('retention'),Math.sqrt(.41578946));
    gl.uniformMatrix2fv(post('feedbackTransform'),false,[.8787555,.12309255,-.16021386,.99957067]);
    gl.activeTexture(gl.TEXTURE1);
    for (const [source, target, size] of [[ramp,half,32],[half,result,4]]) {
        gl.viewport(0,0,size,size);
        gl.bindTexture(gl.TEXTURE_2D,source.texture);
        gl.bindFramebuffer(gl.FRAMEBUFFER,target.framebuffer);
        gl.drawArrays(gl.TRIANGLES,0,3);
    }
    gl.readPixels(3,0,1,1,gl.RGBA,gl.FLOAT,pixel);
    const x = red + .41578946 * (1718.465/1920 - red), y = .41578946 * 236.974/1080;
    if (!(Math.abs(pixel[0]-x)<.001 && Math.abs(pixel[1]-y)<.001))
        throw Error('Canyon subframe history lookup missed the 60 Hz sample: '+pixel);
    gl.activeTexture(gl.TEXTURE0);
    // One 30 Hz draw spans two mirrored 60 Hz lookups. At pixel (0,0) the
    // first tap crosses y=0. Multiplying both matrices first misses that fold.
    const edge = floatTarget(16,[0,0,0,1]);
    gl.bindTexture(gl.TEXTURE_2D,ridge.texture);
    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D,ramp.texture);
    gl.bindFramebuffer(gl.FRAMEBUFFER,edge.framebuffer);
    gl.viewport(0,0,16,16);
    const step = [.75249016,.23120795,-.3009339,.97942036];
    gl.uniform4fv(post('skyTransform'),step);
    gl.uniformMatrix2fv(post('feedbackTransform'),false,step);
    gl.uniform1i(post('mirroredTicks'),1);
    const remaining = .41578946 ** 2;
    gl.uniform1f(post('retention'),remaining);
    gl.drawArrays(gl.TRIANGLES,0,3);
    gl.readPixels(0,0,1,1,gl.RGBA,gl.FLOAT,pixel);
    if (Math.abs(pixel[0]-(red+remaining*(.47088199-red)))>.001 ||
        Math.abs(pixel[1]-remaining*.02744399)>.001)
        throw Error('Canyon missed a mirrored history step: '+pixel);
    gl.uniform1i(post('mirroredTicks'),0);
    gl.uniform4f(post('skyTransform'),1,0,0,1);
    gl.activeTexture(gl.TEXTURE0);
    checkCanyonGrain(gl, post, floatTarget, bindCones);
}
