"""Only for a throwaway drive: the vehicle's turn, body and wheel forces as they are, one line each. Changes nothing else."""
p = 'src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java'
s = open(p).read()


def before(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a)
    s = s.replace(a, b + a)


before('   v.motion.set(velocity.x,velocity.y,velocity.z).scale(1/(20*v.speedFactor));\n  }\n  public InheritedRigidBodyVelocity captureReplacementState', '   divtTurn(v,q,velocity,angular);\n')
before(' public static void step(EntityVehicleF_Physics vehicle) {', r''' private static int divtBroken;
 private static boolean divtAsked;
 private static void divtTurn(EntityVehicleF_Physics v, Quaterniond q, Vector3d velocity, Vector3d angular) {
  if (!divtAsked) { divtAsked=true;
   // What Immersive Vehicles makes of a turn that points nearly straight up, down or on its side.
   int bad=0, asked=0;
   for (int yaw=-180; yaw<180; yaw+=15) for (int roll=-180; roll<180; roll+=15) for (double pitch : new double[]{-90,-90+1e-9,-90+1e-7,-90+1e-5,-89.9,-60,0,60,89.9,90-1e-5,90-1e-7,90-1e-9,90}) for (double size : new double[]{1,1+1e-15,1+1e-12,1+1e-8,1+1e-7,1-1e-7}) {
    var t=new Quaterniond().rotateY(Math.toRadians(yaw)).rotateX(Math.toRadians(pitch)).rotateZ(Math.toRadians(roll)); t.set(t.x*size,t.y*size,t.z*size,t.w*size);
    var n=new Matrix3d().set(t); var r=new minecrafttransportsimulator.baseclasses.RotationMatrix();
    r.m00=n.m00();r.m01=n.m10();r.m02=n.m20();r.m10=n.m01();r.m11=n.m11();r.m12=n.m21();r.m20=n.m02();r.m21=n.m12();r.m22=n.m22(); r.convertToAngles(); asked++;
    if (!Double.isFinite(r.angles.x+r.angles.y+r.angles.z) && bad++<12) System.out.println("DIVT N ask yaw="+yaw+" pitch="+pitch+" roll="+roll+" size-1="+(size-1)+" gives "+r.angles.x+" "+r.angles.y+" "+r.angles.z+" m12="+r.m12);
   }
   System.out.println("DIVT N asked="+asked+" broken="+bad);
  }
  var r=v.orientation; boolean ok=Double.isFinite(r.angles.x+r.angles.y+r.angles.z);
  if ((!ok || Math.abs(r.m12)>.9) && divtBroken++<600) System.out.println("DIVT N "+java.time.Instant.now()+" "+v.definition.systemName+(ok?" steep":" BROKEN")+" angles="+r.angles.x+","+r.angles.y+","+r.angles.z
    +" row1="+r.m10+","+r.m11+","+r.m12+" q="+q.x+","+q.y+","+q.z+","+q.w+" size-1="+(q.lengthSquared()-1)+" v="+velocity.x+","+velocity.y+","+velocity.z+" w="+angular.x+","+angular.y+","+angular.z);
 }
''')
before('   pendingInheritedVelocity.stage(v, existingBody.captureReplacementState(v));', '   existingBody.divtRebuilt(v);\n')
before('  boolean chassisBoundsChanged(EntityVehicleF_Physics v) {', r'''  void divtRebuilt(EntityVehicleF_Physics v) {
   var b=@BOUNDS@;
   System.out.println("DIVT W "+level.getServer().getTickCount()+" "+v.definition.systemName+" NEW BODY z="+(float)v.position.z+" was center="+vfull(center)+" half="+vfull(halfExtents)+" now "+vfull(b[0])+" to "+vfull(b[1]));
  }
''')
before('   for (int i=0;i<hits.size();i++) {\n    var h=hits.get(i); var wheel=h.wheel(); var tire=results[i];', r'''   if (level.getServer().getTickCount()%3==0) {
    var line=new StringBuilder("DIVT W "+level.getServer().getTickCount()+" "+v.definition.systemName+String.format(java.util.Locale.ROOT," z=%.2f y=%.2f up=%.3f nose=%.4f v=(%.2f,%.2f,%.2f) drive=%.0f thr=%.2f |",
      v.position.z,v.position.y,up.y,bodyForward.y,velocity.x,velocity.y,velocity.z,drive,v.throttleVar.currentValue));
    for (int i=0;i<hits.size();i++) { var h=hits.get(i); line.append(String.format(java.util.Locale.ROOT," %.1f:%.0f:%.0f:%.0f",h.wheel().localOffset.z,h.normal(),results[i].longitudinal(),results[i].lateral())); }
    System.out.println(line);
   }
''')
s = s.replace('@BOUNDS@', 'computeChassisBounds(v,standsOnGear)' if 'computeChassisBounds(EntityVehicleF_Physics v, boolean' in s else 'computeChassisBounds(v)')
open(p, 'w').write(s)
