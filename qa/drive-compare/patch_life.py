"""Only for a throwaway drive, after patch_turns.py: every server tick of a vehicle's life, one line each, printed and nothing else changed.
DIVT L <tick> <vehicle> div    a tick this body drove: its number, its own step count, whether its boxes are there
DIVT L <tick> <vehicle> native a tick Immersive Vehicles moved it itself, because no body did
DIVT L <tick> <vehicle> build / remove <by>, and "again" with the reason when a body is replaced on purpose"""
import re
p = 'src/main/java/io/github/brooswitminecraft/div/PhysicsBridge.java'
s = open(p).read()


def before(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a)
    s = s.replace(a, b + a)


def after(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a)
    s = s.replace(a, a + b)


before(' public static void step(EntityVehicleF_Physics vehicle) {', r''' private static int divtBodies;
 private static long divtTick(EntityVehicleF_Physics v) { return ((WorldAccessor)v.world).div$level().getServer().getTickCount(); }
 public static void divtNative(EntityVehicleF_Physics v, String what) {
  if (!v.world.isClient()) System.out.println("DIVT L "+divtTick(v)+" "+v.definition.systemName+" native "+what+" body="+(registry.get(v) instanceof Body b ? "#"+b.divtNumber : "none"));
 }
 private static String divtBy() {
  return java.util.Arrays.stream(new Throwable().getStackTrace()).skip(2).filter(e->e.getClassName().startsWith("io.github.brooswitminecraft")||e.getClassName().startsWith("minecrafttransportsimulator")).limit(4).map(e->e.getMethodName()+":"+e.getLineNumber()).collect(java.util.stream.Collectors.joining("<"));
 }
''')
after('  if (body != null) body.step(vehicle);\n', '''  if (body instanceof Body b) System.out.println("DIVT L "+divtTick(vehicle)+" "+vehicle.definition.systemName+" div body=#"+b.divtNumber+" steps="+b.debugStepInvocationCount+" boxes="+b.isActive()
    +String.format(java.util.Locale.ROOT," z=%.3f y=%.3f v=%.3f,%.3f,%.3f", vehicle.position.z, vehicle.position.y, vehicle.motion.x*vehicle.speedFactor*20, vehicle.motion.y*vehicle.speedFactor*20, vehicle.motion.z*vehicle.speedFactor*20));
''')
after('   var old = registry.deactivate(v);\n', '')
after('   existingBody.divtRebuilt(v);\n', '   existingBody.divtAgain(v, rebuildPlan);\n')
before('  void divtRebuilt(EntityVehicleF_Physics v) {', '''  int divtNumber;
  void divtAgain(EntityVehicleF_Physics v, TickPlan plan) {
   var b=@BOUNDS@; var c=new Vector3d(b[0]).add(b[1]).mul(.5); var h=new Vector3d(b[1]).sub(b[0]).mul(.5);
   System.out.println("DIVT L "+divtTick(v)+" "+v.definition.systemName+" again body=#"+divtNumber+" steps="+debugStepInvocationCount+" boxes="+isActive()+" hull="+chassisBoundsChanged(v)
     +" two="+(twoBodyActive!=useTwoBody(EXPERIMENTAL_TWO_BODY_CHASSIS,plan))+" taper="+endTaperEligibilityChanged(plan)
     +String.format(java.util.Locale.ROOT," moved=%.5f,%.5f", center.distance(c), halfExtents.distance(h)));
  }
''')
after('  public void remove() {\n', '   System.out.println("DIVT L "+level.getServer().getTickCount()+" - remove body=#"+divtNumber+" steps="+debugStepInvocationCount+" by="+divtBy());\n')
m = re.search(r'\n  Body\(ServerLevel level, EntityVehicleF_Physics v, Overrides\.Tuning tuning\) \{\n   this\.level=level;', s)
assert m
s = s[:m.end()] + ' divtNumber=++divtBodies; System.out.println("DIVT L "+divtTick(v)+" "+v.definition.systemName+" build body=#"+divtNumber+" by="+divtBy());' + s[m.end():]
# Every tick near the ramp's foot, not every third.
a = 'if (level.getServer().getTickCount()%3==0) {\n    var line=new StringBuilder("DIVT W '
assert s.count(a) == 1
s = s.replace(a, a.replace('%3==0', '%3==0 || v.position.z>994 && v.position.z<1006'))
s = s.replace('@BOUNDS@', 'computeChassisBounds(v,standsOnGear)' if 'computeChassisBounds(EntityVehicleF_Physics v, boolean' in s else 'computeChassisBounds(v)')
open(p, 'w').write(s)

p = 'src/main/java/io/github/brooswitminecraft/div/mixin/VehicleMovementMixin.java'
s = open(p).read()
after('  boolean divActive = PhysicsBridge.active(vehicle);\n', '  if (!divActive) PhysicsBridge.divtNative(vehicle, "move");\n')
a = '  if (PhysicsBridge.active((EntityVehicleF_Physics)(Object)this)) ci.cancel();\n'
assert s.count(a) == 1
s = s.replace(a, a + '  else PhysicsBridge.divtNative((EntityVehicleF_Physics)(Object)this, "ground");\n')
open(p, 'w').write(s)
