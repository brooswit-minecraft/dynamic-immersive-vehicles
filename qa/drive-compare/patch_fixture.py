"""Only for a throwaway drive, after patch_turns.py and patch_life.py. Two things, both only while DIVT_FIXTURE is set:
the throttle a review's fixture used (.8 below 5 m/s, none above, from the first press of the key on), and one line of forces every tick."""
p = 'src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java'
s = open(p).read()
# the way each wheel is pushed: its own (#85 as it is now), or one for the whole vehicle (before)
PUSH = 'wheelPush[i]' if 'wheelPush[i]' in s else 'roadPush' if 'roadPush' in s else 'up'


def once(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a)
    s = s.replace(a, b)


once('if (level.getServer().getTickCount()%3==0 || v.position.z>994 && v.position.z<1006) {', 'if (System.getenv("DIVT_FIXTURE")!=null ? divtPressed : level.getServer().getTickCount()%3==0 || v.position.z>994 && v.position.z<1006) {')
once('   double rawDrive=0;\n', '''   if (System.getenv("DIVT_FIXTURE")!=null) {
    if (v.throttleVar.currentValue>0) divtPressed=true;
    if (System.getenv("DIVT_GAS")!=null) v.throttleVar.currentValue=Math.min(v.throttleVar.currentValue,Double.parseDouble(System.getenv("DIVT_GAS")));
    else if (divtPressed && v.brakeVar.currentValue==0) v.throttleVar.currentValue=Math.hypot(velocity.x,velocity.z)<Double.parseDouble(System.getenv("DIVT_CUT"))?(Double.parseDouble(System.getenv("DIVT_CUT"))>50?1:.8):0;
   }
   double rawDrive=0;
''')
once('  void divtRebuilt(EntityVehicleF_Physics v) {', '  private boolean divtPressed, divtTold;\n  void divtRebuilt(EntityVehicleF_Physics v) {')
once('    System.out.println(line);\n', '''    double fx=0,fy=0,fz=0; for (int i=0;i<hits.size();i++) { var h=hits.get(i); var f=new Vector3d(PUSH_OF).mul(h.normal()).fma(results[i].longitudinal(),h.forward()).fma(results[i].lateral(),h.right()); fx+=f.x; fy+=f.y; fz+=f.z; line.append(String.format(java.util.Locale.ROOT," c%.3f@%.2f,%.2f/%.3f,%.3f,%.3f",h.compression(),h.point().y+pose.position().y,h.point().z+pose.position().z,PUSH_OF.y,PUSH_OF.z,h.forward().y)); }
    if (!divtTold && !hits.isEmpty()) { divtTold=true; double lo=9,hi=-9; for (var h:hits) { lo=Math.min(lo,h.wheel().localOffset.z); hi=Math.max(hi,h.wheel().localOffset.z); }
     try { java.nio.file.Files.writeString(java.nio.file.Path.of("qa-wheels"),lo+" "+hi); } catch (java.io.IOException e) { System.out.println("DIVT wheels "+e); } }
    int gear=99; double rpm=0; for (var part:v.allParts) if (part instanceof PartEngine e) { gear=(int)e.currentGearVar.currentValue; rpm=e.rpm; }
    line.append(String.format(java.util.Locale.ROOT," | F=%.0f,%.0f,%.0f com=%.3f,%.3f,%.3f w=%.3f,%.3f,%.3f up=%.3f,%.3f,%.3f gear=%d rpm=%.0f brake=%.2f park=%s mass=%.0f",fx,fy,fz,comVelocity.x,comVelocity.y,comVelocity.z,angular.x,angular.y,angular.z,up.x,up.y,up.z,gear,rpm,v.brakeVar.currentValue,v.parkingBrakeVar.isActive,mass));
    System.out.println(line);
'''.replace('PUSH_OF', PUSH))
open(p, 'w').write(s)
