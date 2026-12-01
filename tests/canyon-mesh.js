// Read vertex outputs before rasterization so depth, blur and camera projection cannot hide a seam.
function checkCanyonMesh(gl, compile, terrainVertex, terrainFragment) {
    const p = gl.createProgram();
    gl.attachShader(p, compile(gl.VERTEX_SHADER, terrainVertex));
    gl.attachShader(p, compile(gl.FRAGMENT_SHADER, terrainFragment));
    gl.transformFeedbackVaryings(p, ['world', 'normal', 'gl_Position', 'viewAndVisibility', 'blur'], gl.INTERLEAVED_ATTRIBS);
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(p));
    gl.useProgram(p);
    const u = name => gl.getUniformLocation(p, name);
    const rows = 14;
    gl.uniform1i(u('joinedRows'), rows);
    gl.uniform1i(u('newest'), 127);
    gl.uniform3f(u('forward'), 0, 0, -1);
    gl.uniform2f(u('terrainScale'), 1, 1);
    gl.uniform2f(u('lens'), 1, 1);
    gl.uniform2f(u('fogDepth'), 10, 40);
    gl.uniform2f(u('focus'), 5, 50);
    gl.uniform3f(u('lineShape'), -10, 0, 0);
    gl.uniform2f(u('rowEffect'), 0, -60);
    const height = (x, z) => .03 * (x-60)**2 + .12 * (z-8)**2;
    const texels = new Float32Array(128*128);
    for (let z=0; z<128; z++) {
        for (let x=0; x<128; x++) texels[z*128+x] = height(x,z);
        texels.set([5,1,1.1,20], z*128+30);
        texels.set([9,11,11,9], z*128+42);
    }
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.R32F, 128, 128, 0, gl.RED, gl.FLOAT, texels);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    const buffer = gl.createBuffer();
    gl.bindBuffer(gl.TRANSFORM_FEEDBACK_BUFFER, buffer);
    gl.bufferData(gl.TRANSFORM_FEEDBACK_BUFFER, 15*4, gl.STREAM_READ);
    gl.bindBufferBase(gl.TRANSFORM_FEEDBACK_BUFFER, 0, buffer);
    gl.enable(gl.RASTERIZER_DISCARD);
    function read(id, smooth) {
        gl.uniform1i(u('smoothTerrain'), smooth ? 1 : 0);
        gl.beginTransformFeedback(gl.POINTS);
        gl.drawArrays(gl.POINTS, id, 1);
        gl.endTransformFeedback();
        const data = new Float32Array(15);
        gl.getBufferSubData(gl.TRANSFORM_FEEDBACK_BUFFER, 0, data);
        return data;
    }
    function near(actual, expected) {
        if (!(Math.abs(actual - expected) < .0001)) throw Error('Canyon mesh: '+actual+' != '+expected);
    }
    const sub = (x,z) => read(2*x + 255*2*z, true);
    const standard = (x,z) => read(x + 128*2*z, false);
    for (const gain of [0, .5, 1]) {
        gl.uniform1f(u('audioHeightGain'), gain);
        near(standard(65,10)[1], gain * height(65,10));
    }
    const corner = standard(65,10);
    sub(65,10).forEach((v,i) => near(v, corner[i]));
    const midRow = standard(65,10.5);
    near(midRow[1], height(65,10.5));
    near(-midRow[5]/midRow[4], .24*(10.5-8));
    for (const [x,z] of [[65.5,10],[65,10.5],[65.5,10.5]]) {
        const [wx, h, wz, nx, ny, nz] = sub(x,z);
        near(wx, x-64); near(wz, z); near(h, height(x,z));
        near(-nx/ny, .06*(x-60)); near(-nz/ny, .24*(z-8));
    }
    const peak = sub(31.5,10)[1];
    if (!(peak >= 1 && peak <= 1.1)) throw Error('Canyon midpoint overshot a sharp ridge: '+peak);
    near(sub(43.5,10)[1],11.25);
    near(sub(43.5,10)[3],0);
    near(sub(65.5,rows)[1], (height(65,rows)+height(66,rows))/2);
    // The audio grid rises through the eye while the camera is between four vertices.
    gl.uniform3f(u('eye'),1.25,-15,10.25);
    for (const x of [65,65.5,66]) for (const z of [10,10.5,11]) {
        if (sub(x,z)[1] > -17) throw Error('Smooth terrain crossed the camera');
        if (Number.isInteger(x) && standard(x,z)[1] > -17)
            throw Error('Standard terrain crossed the camera');
    }
    near(standard(80,10)[1],height(80,10));
    // Stock interpolates normalized vertex view directions, radial visibility and focus.
    gl.uniform3f(u('lineShape'),10,0,0);
    gl.uniform2f(u('detailScale'),1,1);
    const ridge = standard(80,10);
    const toEye = [1.25-ridge[0], -15-ridge[1], 10.25-ridge[2]];
    const distance = Math.hypot(...toEye);
    toEye.forEach((delta, axis) => near(ridge[10+axis], delta/distance));
    near(ridge[13], 1-(distance-10)/30);
    near(ridge[14], (distance-5)/50);
    gl.uniform3f(u('lineShape'),-10,0,0);
    gl.uniform3f(u('eye'),0,0,0);
    gl.uniform3f(u('forward'), 0, 0, 1);
    near(sub(127-65.5,rows-10.5)[1], height(65.5,10.5));
    near(standard(127-65,rows-10.5)[1], height(65,10.5));
    for (const depth of [.05,.15,9000,12000]) {
        gl.uniform3f(u('eye'),0,0,10-depth);
        const clip = sub(127-65,rows-10);
        const inside = Math.abs(clip[8]) <= clip[9];
        if (inside !== (depth>.1 && depth<10000)) throw Error('Canyon clip plane at depth '+depth);
    }
    gl.uniform1i(u('separateRows'), 1);
    for (let id=0; id<4; id++) {
        const loose = read(id,false);
        if (id === 0 && Math.abs(loose[1]-height(0,rows)) < .1) throw Error('Expected a displaced loose tile');
        read(id,true).forEach((v,i) => near(v,loose[i]));
    }
    // The same cell straddles the far cutoff before and after the ring commits a row.
    gl.uniform2f(u('rowEffect'),0,128);
    const tail = new Float32Array(128*2);
    tail.fill(2,0,128);
    tail.fill(10,128);
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,126,128,2,gl.RED,gl.FLOAT,tail);
    gl.uniform1i(u('joinedRows'),127);
    gl.uniform1f(u('progress'),1);
    const beforeCommit = [0,1,2,3].map(id => read(id,false));
    for (const phase of [.05,.5,.95]) {
        gl.uniform1f(u('progress'),phase);
        const guard = read(1,false);
        near(guard[1],2+8*phase**2*(3-2*phase));
        near(guard[2],128-phase);
        if (guard[2] <= 126.9) throw Error('The guard row ended before the moving cutoff');
    }
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,1,gl.RED,gl.FLOAT,new Float32Array(128).fill(32));
    gl.uniform1i(u('joinedRows'),126);
    gl.uniform1i(u('newest'),128);
    gl.uniform1f(u('progress'),0);
    beforeCommit.forEach((vertex,id) => read(id,false).forEach((v,i) => near(v,vertex[i])));
    gl.uniform1f(u('progress'),.5);
    near(read(1,false)[1],21);
    gl.uniform1f(u('progress'),1);
    near(read(1,false)[1],32);

    // At a steady input the narrow Voyage 06 ridge must not pulse as it crosses mesh rows.
    gl.uniform1i(u('separateRows'),0);
    gl.uniform1i(u('joinedRows'),rows);
    gl.uniform1i(u('newest'),127);
    gl.uniform3f(u('forward'),0,0,-1);
    gl.uniform3f(u('eye'),0,100,10);
    gl.uniform3f(u('lineShape'),10,5.40999,0);
    gl.uniform2f(u('detailScale'),1,1.48998);
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,128,gl.RED,gl.FLOAT,texels.fill(2.5));
    const crest = [];
    for (let i=0; i<=16; i++) {
        const phase = i/16, row = Math.floor(phase*2)/2, weight = 2*(phase-row);
        gl.uniform1f(u('progress'),phase);
        const a = standard(65,10+row)[1], b = standard(65,10+row+.5)[1];
        crest.push(a+(b-a)*weight);
    }
    if (Math.min(...crest)<9.8 || Math.max(...crest)-Math.min(...crest)>1.2)
        throw Error('Canyon narrow ridge changed height across mesh rows: '+crest);
    gl.disable(gl.RASTERIZER_DISCARD);
    gl.bindBufferBase(gl.TRANSFORM_FEEDBACK_BUFFER, 0, null);
    gl.deleteBuffer(buffer);
    // Voyage 02's two-row stripe crosses a flat surface. Its peak should hold between rows.
    gl.bindFramebuffer(gl.FRAMEBUFFER,null);
    gl.viewport(-31,-31,63,63);
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,128,gl.RED,gl.FLOAT,texels.fill(2.5));
    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array(4));
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);
    gl.uniform1i(u('surfacePalette'),1);
    gl.uniform1i(u('separateRows'),0);
    gl.uniform1i(u('smoothTerrain'),0);
    gl.uniform1i(u('joinedRows'),rows);
    gl.uniform3f(u('eye'),0,10,10);
    gl.uniform3f(u('forward'),0,-1,0);
    gl.uniform3f(u('right'),1,0,0);
    gl.uniform3f(u('up'),0,0,1);
    gl.uniform3f(u('lineShape'),10,0,0);
    gl.uniform2f(u('detailScale'),1,2);
    gl.uniform1f(u('fadeColour'),1);
    gl.uniform1f(u('terrainGain'),1);
    gl.uniform3f(u('lineColour'),0,1,0);
    const terrainIndices = [];
    for (let z=0; z<2*rows; z++) {
        terrainIndices.push(128*z);
        for (let x=0; x<128; x++) terrainIndices.push(128*z+x,128*(z+1)+x);
        terrainIndices.push(128*(z+2)-1);
    }
    const indexBuffer = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, indexBuffer);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(terrainIndices), gl.STATIC_DRAW);
    for (const phase of [0,.25,.5,.75,1]) {
        gl.uniform1f(u('progress'),phase);
        gl.drawElements(gl.TRIANGLE_STRIP,terrainIndices.length,gl.UNSIGNED_SHORT,0);
        const rgba = new Uint8Array(4);
        gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
        if (Math.abs(rgba[1]-128)>1) throw Error('Canyon scan line dimmed between rows: '+phase+' / '+rgba[1]);
    }
    gl.deleteBuffer(indexBuffer);
    gl.activeTexture(gl.TEXTURE0);
    gl.deleteProgram(p);
}
