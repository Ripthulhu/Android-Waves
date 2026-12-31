// Read vertex outputs before rasterization so depth, blur and camera projection cannot hide a seam.
function checkCanyonMesh(gl, compile, terrainVertex, terrainFragment) {
    const p = gl.createProgram();
    gl.attachShader(p, compile(gl.VERTEX_SHADER, terrainVertex));
    gl.attachShader(p, compile(gl.FRAGMENT_SHADER, terrainFragment));
    gl.transformFeedbackVaryings(p, ['world', 'normal', 'gl_Position', 'viewAndVisibility', 'blur', 'across'], gl.INTERLEAVED_ATTRIBS);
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
    gl.uniform2f(u('rowEffect'), 0, rows);
    const height = (x, z) => .03 * (x-60)**2 + .12 * (z-8)**2;
    const texels = new Float32Array(128*128);
    for (let z=0; z<128; z++) {
        for (let x=0; x<128; x++) texels[z*128+x] = height(x,z);
        texels.set([5,1,1.1,20], z*128+30);
        texels.set([9,11,11,9], z*128+42);
    }
    // Keep analytic curves at full precision. Use the actual half-float format for the capture below.
    function paired(values) {
        const rgba = new Float32Array(4 * values.length);
        for (let i=0; i<values.length; i++) rgba[4*i] = rgba[4*i+1] = values[i];
        return rgba;
    }
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA32F, 128, 128, 0, gl.RGBA, gl.FLOAT, paired(texels));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    const buffer = gl.createBuffer();
    gl.bindBuffer(gl.TRANSFORM_FEEDBACK_BUFFER, buffer);
    gl.bufferData(gl.TRANSFORM_FEEDBACK_BUFFER, 16*4, gl.STREAM_READ);
    gl.bindBufferBase(gl.TRANSFORM_FEEDBACK_BUFFER, 0, buffer);
    gl.enable(gl.RASTERIZER_DISCARD);
    function read(id, smooth) {
        gl.uniform1i(u('smoothTerrain'), smooth ? 1 : 0);
        gl.beginTransformFeedback(gl.POINTS);
        gl.drawArrays(gl.POINTS, id, 1);
        gl.endTransformFeedback();
        const data = new Float32Array(16);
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
    // The light spans two rows, even though the geometry is subdivided every half row.
    near(-midRow[5]/midRow[4], .48*(10.5-8));
    for (const [x,z] of [[65.5,10],[65,10.5],[65.5,10.5]]) {
        const [wx, h, wz, nx, ny, nz] = sub(x,z);
        near(wx, x-64); near(wz, z); near(h, height(x,z));
        near(-nx/ny, .06*(x-60)); near(-nz/ny, .48*(z-8));
    }
    const peak = sub(31.5,10)[1];
    if (!(peak >= 1 && peak <= 1.1)) throw Error('Canyon midpoint overshot a sharp ridge: '+peak);
    near(sub(43.5,10)[1],11.25);
    near(sub(43.5,10)[3],0);
    const edge = standard(65,rows);
    sub(65.5,rows).forEach((v,i) => near(v,edge[i]));
    // The grid bends with each row's slide. Surface detail follows its original column.
    const slides = Float32Array.from({length:128}, (_,z) => z*.125);
    gl.uniform1fv(u('rowSlides'),slides);
    for (const sample of [standard,sub]) {
        const x = sample === sub ? 65.5 : 65;
        const vertex = sample(x,10.5);
        near(vertex[0],x-64-10.5*.125); near(vertex[1],height(x,10.5)); near(vertex[2],10.5);
        near(-vertex[5]/vertex[4],2*(.24*2.5+.125*.06*(x-60)));
        near(vertex[15],(x-63.5)/127);
    }
    // The close silhouette follows the same cubic at quarter steps. Keep the
    // original corner and midpoint attributes and project at several aspect ratios.
    const band = (first,count,offset=0) => gl.uniform3i(u('refinedRows'),first,count,offset);
    const same = (a,b) => a.forEach((v,i) => near(v,b[i]));
    const refined = (x,z,first=0) => read(2*x + 255*(4*z-2*first), true);
    gl.uniform3f(u('eye'),0,6,12);
    gl.uniform3f(u('forward'),0,-12/13,-5/13);
    gl.uniform3f(u('right'),1,0,0);
    gl.uniform3f(u('up'),0,5/13,-12/13);
    for (const [w,h] of [[960,540],[1920,1080],[1080,2400],[3840,2160]]) {
        gl.uniform2f(u('lens'),w/h,4);
        band(0,0);
        const corner = sub(65.5,10), half = sub(65.5,10.5);
        band(0,13);
        same(refined(65.5,10),corner);
        same(refined(65.5,10.5),half);
        for (const z of [10.25,10.75]) {
            const x = 65.5, v = refined(x,z);
            near(v[0],x-64-.125*z); near(v[1],height(x,z)); near(v[2],z);
            near(-v[5]/v[4],2*(.24*(z-8)+.125*.06*(x-60)));
            near(v[6],4*v[0]*h/w);
            const dy = height(x,z)-6, dz = z-12;
            const expected = 2*h*(5*dy-12*dz)/(-12*dy-5*dz);
            const projected = .5*h*v[7]/v[9];
            if (Math.abs(projected-expected) > .002) throw Error('Canyon quarter step missed the ridge');
            const chord = .5*h*(corner[7]+half[7])/(corner[9]+half[9]);
            if (z === 10.25 && chord-projected < .0009*h)
                throw Error('Canyon close ridge was still a straight half step');
        }
    }
    // A quarter step starts as its preceding vertex one row behind the tile join.
    same(refined(65,12.25),refined(65,12));
    same(refined(65,12.75),refined(65,12.5));
    gl.uniform1f(u('progress'),.5);
    near(refined(65,12.25)[2],12.125-.5);
    gl.uniform1f(u('progress'),0);
    gl.uniform2f(u('lens'),1,1);
    gl.uniform3f(u('up'),0,1,0);
    gl.uniform1i(u('joinedRows'),127);
    gl.uniform2f(u('rowEffect'),0,128);
    gl.uniform3f(u('eye'),0,2000,100);
    band(86,28);
    for (const z of [86,86.5,113,113.5])
        same(refined(65,z+.25,86),refined(65,z,86));
    // Split a 310-strip mesh at the final row of the reusable 16-bit index buffer.
    for (const direction of [-1,1]) {
        gl.uniform3f(u('forward'),0,0,direction);
        band(86,28);
        const last = read(254*255+130,true);
        band(86,28,254);
        same(read(130,true),last);
        near(last[2],direction < 0 ? 106.5 : 28);
    }
    gl.uniform3f(u('forward'),0,0,-1);
    gl.uniform1f(u('progress'),1);
    band(87,28);
    const rolling = refined(65.5,101.25,87);
    gl.uniform1i(u('newest'),128);
    gl.uniform1f(u('progress'),0);
    band(86,28);
    same(refined(65.5,100.25,86),rolling);
    band(0,0);
    gl.uniform1i(u('newest'),127);
    gl.uniform1i(u('joinedRows'),rows);
    gl.uniform2f(u('rowEffect'),0,rows);
    gl.uniform3f(u('eye'),0,0,0);
    // At a fixed Blue 03 UV, stock vertices retained the slide of each row.
    slides[9] = 24-22.609375;
    slides[10] = 24-22.328125;
    slides[11] = 24-21.875;
    gl.uniform1fv(u('rowSlides'),slides);
    gl.uniform2f(u('terrainScale'),1,2.45);
    for (const z of [9,10,11]) near(sub(88,z)[0],(24-slides[z])*2.45);
    gl.uniform2f(u('terrainScale'),1,1);
    gl.uniform1fv(u('rowSlides'),slides.fill(0));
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
    gl.uniform2f(u('rowEffect'),0,-60);
    gl.uniform1i(u('separateRows'), 1);
    for (let id=0; id<4; id++) {
        const loose = read(id,false);
        if (id === 0 && Math.abs(loose[1]-height(0,rows)) < .1) throw Error('Expected a displaced loose tile');
        band(86,28,254);
        read(id,true).forEach((v,i) => near(v,loose[i]));
        band(0,0);
    }
    // This loose tile rises three units from the ridge into the eye. Its four
    // corners should close together, then recover the full tile away from the lens.
    gl.uniform1i(u('joinedRows'),15);
    gl.uniform2f(u('rowEffect'),0,-43);
    for (const x of [-63.5,-60,-55.5]) {
        gl.uniform3f(u('eye'),x,0,15.5);
        const tile = [0,1,2,3].map(id => read(id,false));
        const width = tile[2][0]-tile[0][0];
        if (x === -63.5) near(width,0);
        else if (x === -55.5) near(width,1);
        else if (!(width > 0 && width < 1)) throw Error('Canyon tile changed size abruptly');
        near(tile[3][0]-tile[1][0],width);
        near(tile[1][2]-tile[0][2],width);
        near(tile[3][2]-tile[2][2],width);
    }
    gl.uniform3f(u('eye'),0,0,0);
    // The same cell straddles the far cutoff before and after the ring commits a row.
    gl.uniform2f(u('rowEffect'),0,128);
    const tail = new Float32Array(128*2);
    tail.fill(2,0,128);
    tail.fill(10,128);
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,126,128,2,gl.RGBA,gl.FLOAT,paired(tail));
    gl.uniform1i(u('joinedRows'),127);
    slides[126] = 1;
    slides[127] = 2;
    slides[0] = 3;
    gl.uniform1fv(u('rowSlides'),slides);
    gl.uniform1f(u('progress'),1);
    const beforeCommit = [0,1,2,3].map(id => read(id,false));
    for (const phase of [.05,.5,.95]) {
        gl.uniform1f(u('progress'),phase);
        const guard = read(1,false);
        near(guard[0],-65-phase**2*(3-2*phase));
        near(guard[1],2+8*phase**2*(3-2*phase));
        near(guard[2],128-phase);
        if (guard[2] <= 126.9) throw Error('The guard row ended before the moving cutoff');
    }
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,1,gl.RGBA,gl.FLOAT,paired(new Float32Array(128).fill(32)));
    gl.uniform1i(u('joinedRows'),126);
    gl.uniform1i(u('newest'),128);
    gl.uniform1f(u('progress'),0);
    beforeCommit.forEach((vertex,id) => read(id,false).forEach((v,i) => near(v,vertex[i])));
    gl.uniform1f(u('progress'),.5);
    near(read(1,false)[0],-66.5);
    near(read(1,false)[1],21);
    gl.uniform1f(u('progress'),1);
    near(read(1,false)[1],32);
    gl.uniform1fv(u('rowSlides'),slides.fill(0));

    // Voyage 04 joins row 119 at phase .4, then carries that same strip across the ring wrap.
    // Include a low patch outside the camera ceiling with a changing scan target.
    const joining = new Float32Array(4*4*4);
    for (let i=0; i<16; i++) joining.set([.05,.02*i,.01,.015],4*i);
    gl.texSubImage2D(gl.TEXTURE_2D,0,69,118,4,4,gl.RGBA,gl.FLOAT,joining);
    gl.uniform3f(u('forward'),0,0,-1);
    gl.uniform3f(u('eye'),0,100,10);
    gl.uniform3f(u('lineShape'),117.8,11.31,.31);
    gl.uniform2f(u('detailScale'),10.0254,1.77999);
    gl.uniform2f(u('rowEffect'),.040003,119.6);
    gl.uniform1i(u('newest'),127);
    gl.uniform1f(u('progress'),.4);
    gl.uniform1i(u('joinedRows'),119);
    const tile = [0,1,2,3].map(id => read(id,false));
    gl.uniform1i(u('separateRows'),0);
    for (const sample of [standard,sub]) {
        gl.uniform1i(u('newest'),127);
        gl.uniform1i(u('joinedRows'),120);
        gl.uniform1f(u('progress'),.4);
        // The extra vertices start at the loose tile's corners, preserving its diagonal.
        for (const x of sample === sub ? [0,.5,1] : [0,1]) for (const z of [119,119.5,120]) {
            const corner = tile[2*Math.floor(x)+Math.floor(z)-119];
            sample(x,z).forEach((v,i) => near(v,corner[i]));
        }
        gl.uniform1f(u('progress'),1);
        const x = sample === sub ? 65.5 : 65;
        const before = sample(x,119.5), low = sample(x+5,119.5);
        near(before[2],118 + .5 * .648);
        gl.uniform1i(u('newest'),128);
        gl.uniform1i(u('joinedRows'),119);
        gl.uniform1f(u('progress'),0);
        sample(x,118.5).forEach((v,i) => near(v,before[i]));
        sample(x+5,118.5).forEach((v,i) => near(v,low[i]));
    }

    // At a steady input the narrow Voyage 06 ridge must not pulse as it crosses mesh rows.
    gl.uniform2f(u('rowEffect'),0,rows);
    gl.uniform1i(u('separateRows'),0);
    gl.uniform1i(u('joinedRows'),rows);
    gl.uniform1i(u('newest'),127);
    gl.uniform3f(u('forward'),0,0,-1);
    gl.uniform3f(u('eye'),0,100,10);
    gl.uniform3f(u('lineShape'),10,5.40999,0);
    gl.uniform2f(u('detailScale'),1,1.48998);
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,128,gl.RGBA,gl.FLOAT,paired(texels.fill(2.5)));
    const crest = [];
    for (let i=0; i<=16; i++) {
        const phase = i/16, row = Math.floor(phase*2)/2, weight = 2*(phase-row);
        gl.uniform1f(u('progress'),phase);
        const a = standard(65,10+row)[1], b = standard(65,10+row+.5)[1];
        crest.push(a+(b-a)*weight);
    }
    if (Math.min(...crest)<9.8 || Math.max(...crest)-Math.min(...crest)>1.2)
        throw Error('Canyon narrow ridge changed height across mesh rows: '+crest);

    // Blue 03 draw 1016, translated by 139 rows. Vertex 19274 has distinct spring/target
    // heights. Vertex 11056 and its neighbours pin the lighting before fog, detail and glare.
    const blue = new Float32Array(4*128*128);
    const put = (x,z,h,target) => blue.set([h,target,0,0],4*(128*z+x));
    put(82,27,.054962158203125,.157958984375);
    put(76,10,.047454833984375,.12457275390625);
    put(75,10,.05072021484375,0); put(77,10,.0443115234375,0);
    put(76, 9,.0286407470703125,0); put(76,11,.046234130859375,0);
    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA16F,128,128,0,gl.RGBA,gl.FLOAT,blue);
    gl.uniform1i(u('joinedRows'),32);
    gl.uniform1f(u('progress'),0);
    gl.uniform2f(u('rowEffect'),.22,32);
    gl.uniform2f(u('terrainScale'),10.5,2.45);
    gl.uniform2f(u('detailScale'),19.1,31.1);
    gl.uniform3f(u('lineShape'),35.5666045,14,.18);
    gl.uniform3f(u('eye'),71,20,-10.4333955);
    slides[9] = 12-10.4375; slides[10] = 12-10.375; slides[11] = 12-10.3359375;
    slides[27] = 18-16.875;
    gl.uniform1fv(u('rowSlides'),slides);
    for (const sample of [standard,sub]) {
        near(sample(82,27)[1],.5554866);
        const v = sample(76,10);
        near(v[1],.6480735);
        near(v[3],.041851); near(v[4],.973923); near(v[5],-.222986);
        near(v[3]*v[10]+v[4]*v[11]+v[5]*v[12],.47249565);
    }

    // The valley survives the startup fade. Changing only the raw target pulls
    // the scan line towards it without tilting a flat patch's reflection.
    gl.uniform1fv(u('rowSlides'),slides.fill(0));
    gl.uniform2f(u('terrainScale'),1,1);
    gl.uniform3f(u('lineShape'),10,0,0);
    const flat = [.25,.5,.125,.25];
    for (let i=0; i<blue.length; i+=4) blue.set(flat,i);
    blue[4*(128*10+66)+1] = 1;
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,128,gl.RGBA,gl.FLOAT,blue);
    for (const gain of [0,.5,1]) {
        gl.uniform1f(u('audioHeightGain'),gain);
        const v = sub(65,10);
        near(v[1],.15+.3*gain);
        near(v[3],0); near(v[4],1); near(v[5],0);
        near(sub(66,10)[1],.15+.4*gain);
    }
    gl.uniform2f(u('rowEffect'),0,rows);
    gl.disable(gl.RASTERIZER_DISCARD);
    gl.bindBufferBase(gl.TRANSFORM_FEEDBACK_BUFFER, 0, null);
    gl.deleteBuffer(buffer);
    // Voyage 02's two-row stripe crosses a flat surface. Its peak should hold between rows.
    gl.bindFramebuffer(gl.FRAMEBUFFER,null);
    gl.viewport(-31,-31,63,63);
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,128,gl.RGBA,gl.FLOAT,paired(texels.fill(2.5)));
    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,1,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array(4));
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);
    gl.uniform1i(u('surfacePalette'),1);
    gl.uniform1i(u('separateRows'),0);
    gl.uniform1i(u('smoothTerrain'),0);
    gl.uniform1i(u('joinedRows'),rows);
    gl.uniform3f(u('fogColour'),0,1,0);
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
    // At depth 10 the stripe contributes half green. At depth 2 the fog does.
    for (const [depth, feature] of [[10,'scan line'],[2,'edge fade']]) {
        gl.uniform3f(u('eye'),0,10,depth);
        for (const phase of [0,.25,.5,.75,1]) {
            gl.uniform1f(u('progress'),phase);
            gl.drawElements(gl.TRIANGLE_STRIP,terrainIndices.length,gl.UNSIGNED_SHORT,0);
            const rgba = new Uint8Array(4);
            gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
            if (Math.abs(rgba[1]-128)>1) throw Error('Canyon '+feature+' changed between rows: '+phase+' / '+rgba[1]);
        }
    }
    // At the stripe centre a raw peak one column away changes the mesh slope,
    // but the flat spring still faces the camera. Red shows the reflection,
    // green shows the target-weighted stripe. The entire patch is before fog.
    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,2,1,0,gl.RGBA,gl.UNSIGNED_BYTE,
        new Uint8Array([0,0,0,255,255,0,0,255]));
    gl.activeTexture(gl.TEXTURE0);
    const patch = [1,3,.5,1];
    for (let i=0; i<blue.length; i+=4) blue.set(patch,i);
    blue[4*(128*10+65)+1] = 9;
    gl.texSubImage2D(gl.TEXTURE_2D,0,0,0,128,128,gl.RGBA,gl.FLOAT,blue);
    gl.uniform1f(u('progress'),0);
    gl.uniform3f(u('eye'),0,10,10);
    gl.uniform2f(u('detailScale'),1,4);
    for (const gain of [0,.5,1]) {
        gl.uniform1f(u('audioHeightGain'),gain);
        gl.drawElements(gl.TRIANGLE_STRIP,terrainIndices.length,gl.UNSIGNED_SHORT,0);
        const rgba = new Uint8Array(4);
        gl.readPixels(0,0,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba);
        const stripe = 255 * .2 * (.6 + 1.4*gain);
        if (Math.abs(rgba[0]-(255-stripe))>1 || Math.abs(rgba[1]-stripe)>1)
            throw Error('Canyon reflection or stripe at gain '+gain+': '+rgba);
    }
    gl.deleteBuffer(indexBuffer);
    gl.activeTexture(gl.TEXTURE0);
    gl.deleteProgram(p);
}
