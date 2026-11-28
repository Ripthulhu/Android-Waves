// Read vertex outputs before rasterization so depth, blur and camera projection cannot hide a seam.
function checkCanyonMesh(gl, compile, terrainVertex) {
    const p = gl.createProgram();
    gl.attachShader(p, compile(gl.VERTEX_SHADER, terrainVertex));
    gl.attachShader(p, compile(gl.FRAGMENT_SHADER, '#version 300 es\nprecision highp float; out vec4 pixel; void main(){pixel=vec4(1.);}'));
    gl.transformFeedbackVaryings(p, ['world', 'normal', 'gl_Position'], gl.INTERLEAVED_ATTRIBS);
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
    gl.uniform3f(u('lineShape'), -10, 0, 0);
    gl.uniform2f(u('rowEffect'), 0, -60);
    const height = (x, z) => .03 * (x-60)**2 + .12 * (z-8)**2;
    const texels = new Float32Array(128*128);
    for (let z=0; z<128; z++) {
        for (let x=0; x<128; x++) texels[z*128+x] = height(x,z);
        texels.set([5,1,1.1,20], z*128+30);
    }
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.R32F, 128, 128, 0, gl.RED, gl.FLOAT, texels);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    const buffer = gl.createBuffer();
    gl.bindBuffer(gl.TRANSFORM_FEEDBACK_BUFFER, buffer);
    gl.bufferData(gl.TRANSFORM_FEEDBACK_BUFFER, 10*4, gl.STREAM_READ);
    gl.bindBufferBase(gl.TRANSFORM_FEEDBACK_BUFFER, 0, buffer);
    gl.enable(gl.RASTERIZER_DISCARD);
    function read(id, smooth) {
        gl.uniform1i(u('smoothTerrain'), smooth ? 1 : 0);
        gl.beginTransformFeedback(gl.POINTS);
        gl.drawArrays(gl.POINTS, id, 1);
        gl.endTransformFeedback();
        const data = new Float32Array(10);
        gl.getBufferSubData(gl.TRANSFORM_FEEDBACK_BUFFER, 0, data);
        return data;
    }
    function near(actual, expected) {
        if (!(Math.abs(actual - expected) < .0001)) throw Error('Canyon mesh: '+actual+' != '+expected);
    }
    const sub = (x,z) => read(2*x + 255*2*z, true);
    const stock = (x,z) => read(z*258 + 2*x + 1, false);
    const corner = stock(65,10);
    sub(65,10).forEach((v,i) => near(v, corner[i]));
    for (const [x,z] of [[65.5,10],[65,10.5],[65.5,10.5]]) {
        const [wx, h, wz, nx, ny, nz] = sub(x,z);
        near(wx, x-64); near(wz, z); near(h, height(x,z));
        near(-nx/ny, .06*(x-60)); near(-nz/ny, .24*(z-8));
    }
    const peak = sub(31.5,10)[1];
    if (!(peak >= 1 && peak <= 1.1)) throw Error('Canyon midpoint overshot a sharp ridge: '+peak);
    near(sub(65.5,rows)[1], (height(65,rows)+height(66,rows))/2);
    // The audio grid rises through the eye while the camera is between four vertices.
    gl.uniform3f(u('eye'),1.25,-15,10.25);
    for (const x of [65,65.5,66]) for (const z of [10,10.5,11]) {
        if (sub(x,z)[1] > -17) throw Error('Smooth terrain crossed the camera');
        if (Number.isInteger(x) && Number.isInteger(z) && stock(x,z)[1] > -17)
            throw Error('Original terrain crossed the camera');
    }
    near(stock(80,10)[1],height(80,10));
    gl.uniform3f(u('eye'),0,0,0);
    gl.uniform3f(u('forward'), 0, 0, 1);
    near(sub(127-65.5,rows-10.5)[1], height(65.5,10.5));
    // The shared diagonal of the cell at (65,10) stays on (65,11) and (66,10).
    const backStrip = (rows-11)*258+1 + 2*(127-66);
    near(read(backStrip+1,false)[0],2);
    near(read(backStrip+1,false)[2],10);
    near(read(backStrip+2,false)[0],1);
    near(read(backStrip+2,false)[2],11);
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
    gl.disable(gl.RASTERIZER_DISCARD);
    gl.bindBufferBase(gl.TRANSFORM_FEEDBACK_BUFFER, 0, null);
    gl.deleteBuffer(buffer);
    gl.deleteProgram(p);
}
