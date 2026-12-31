// Run the pinned LG-XMB port with the captured emitter cadence and worker rounding.
// node tests/export-simulation-reference.cjs ../LG-XMB-standby-fix .build/simulation-check/golden.json
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const source=path.resolve(process.argv[2]);
const Core = require('./particle-worker-reference.cjs')(source);
const Birth=require(path.join(source,'app/ps3-particle-birth.js'));
const context={window:{},atob:s=>Buffer.from(s,'base64').toString('binary')};
vm.runInNewContext(fs.readFileSync(path.join(source,'app/ps3-native-data.js'),'utf8'),context);
const ref=context.window.LGXMBPS3Reference;
const cases=[
  {name:'initial',frames:0,seconds:Math.fround(1/60)},
  {name:'60 fps',frames:120,seconds:Math.fround(1/60)},
  {name:'30 fps',frames:300,seconds:Math.fround(1/30)},
  {name:'slow frames',frames:60,seconds:Math.fround(0.1)},
  {name:'clock wrap',frames:210,seconds:Math.fround(1/60),clock:9.9999,checkpoints:{}},
  {name:'deformation 0',frames:30,seconds:Math.fround(1/30),program:0},
  {name:'deformation 2',frames:30,seconds:Math.fround(1/30),program:2},
  {name:'deformation 3',frames:30,seconds:Math.fround(1/30),program:3}
];

// The pinned TV port held a snapshot for one second. For this single-tick
// replay, model the two 3.01 shader draws (0x4cf74, 0x48e18) independently
// with the pinned shader and the full padded grid. Read back one frame late.
function replayWrap(wave) {
  const f=Math.fround, shader=Core.ffd[wave.program];
  const prior=new Float32Array(4), current=new Float32Array(4);
  const coord=(index,n)=>Math.max(0,Math.min(n-1,index-1))/n;
  let oldTime=f(wave.clock*10), newTime=0, share=1;
  wave.generateLattice=()=>{
    if(wave.clockWraps!==1) throw Error('Expected the reference clock to wrap on the first tick');
    const alpha=f(f(share*share)*f(3-2*share));
    for(let i=0;i<wave.lattice.length/4;i++) {
      const x=coord(i%11,8), y=coord(Math.floor(i/11)%7,4), z=coord(Math.floor(i/77),4);
      shader(x,y,z,oldTime,prior,0);
      shader(x,y,z,newTime,current,0);
      for(let k=0;k<4;k++) {
        const mixed=f(current[k]*(1-alpha)+prior[k]*alpha);
        wave.lattice[4*i+k]=mixed*wave.extent[k]+wave.origin[k];
      }
    }
    const next=f(wave.clock*10);
    oldTime=f(oldTime+f(next-newTime));
    newTime=next;
    if(wave.clock>0) share=Math.max(0,f(share-f(.005)));
  };
}

for(const test of cases) {
  const seed={...ref.wave};
  if(test.clock!==undefined) seed.clock=test.clock;
  if(test.program!==undefined) seed.program=test.program;
  const wave=new Core.Wave(seed,ref.settings);
  if(test.checkpoints) replayWrap(wave);
  const particles=new Core.Particles(ref.particles,new Core.Parameters(ref.particleParams));
  // Runtime host baseline excludes the captured worker's one-count sensor delta.
  particles.params.brownian = Math.fround(.22531099617481232);
  particles.emitter=new Core.Emitter(wave,particles,ref.basis,ref.viewProjection,Birth);
  // These cases advance the sheet once per frame. Emit before the final
  // worker tick so the original worker also integrates every newborn.
  particles.emitter.revision=wave.revision;
  const ticks=Math.round(test.seconds*60);
  for(let i=0;i<test.frames;i++) {
    if(ticks>1) particles.advance((ticks-1)/60,true);
    wave.advance(test.seconds);
    // Last pre-wrap result, first blend, first moving blend, one second,
    // midpoint and the two sides of the nominal 200-frame boundary.
    if(test.checkpoints && [1,2,3,62,102,201,202].includes(i+1))
      test.checkpoints[i+1]=Array.from(wave.controls);
    particles.emitter.emit(ticks);
    particles.advance(1/60,true);
  }
  test.controls=Array.from(wave.controls);
  test.particleCount=particles.count;
  test.instances=Array.from(particles.render.subarray(0,particles.count*8));
}
fs.writeFileSync(process.argv[3],JSON.stringify(cases));
console.log('Exported '+cases.length+' simulation snapshots with pre-worker births');
