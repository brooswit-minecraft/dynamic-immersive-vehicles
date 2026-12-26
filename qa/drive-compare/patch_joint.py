"""Only for a throwaway drive, last of the patches. Three things, printed or asked for by a file, none of them in the mod:
DIVT H <tick> <trailer> ... joint=<which> valid=<..> filters=<kept>/<made>   every 10th tick of a coupled trailer
qa-newbody    the next tick gives the driven vehicle a new body
qa-handback   the next tick gives the driven vehicle a new body, and that body can't be made: Immersive Vehicles gets it back
DIVT LIFT ... what looking for the ground under a new body costs in the running game, with the blocks fetched and with every number of the box
DIVT C ...    what the search for the ground under the tires costs, and what one look under each axle costs, every 200 ticks"""
import os
HERE = 'src/main/java/io/github/brooswitminecraft/div/'
p = HERE + 'PhysicsBridge.java'
s = open(p).read()


def once(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a)
    s = s.replace(a, b)


rays = os.path.exists(HERE + 'TireRays.java')
q = HERE + 'HitchRegistry.java'
h = open(q).read()
a = ' boolean isJointed(K trailer)'
joints = h.count(a) == 1 and 'filters' in h
if joints:
    h = h.replace(a, ''' String divt(K trailer) {
  var own=joints.get(trailer); if (own==null) return "no joint";
  var l=new org.joml.Vector3d(); var t=new org.joml.Vector3d(); if (own.isValid()) own.getJointImpulses(l,t);
  var made=filters.getOrDefault(trailer,java.util.List.of()); int good=0; for (var x : made) if (x.isValid()) good++;
  return "joint="+System.identityHashCode(own)+" valid="+own.isValid()+" impulse="+(float)l.length()+" turn="+(float)t.length()+" filters="+good+"/"+made.size();
 }
''' + a)
    open(q, 'w').write(h)
once('  if (body != null) body.step(vehicle);\n', '''  long divtFrom=System.nanoTime();
  if (body != null) body.step(vehicle);
  divtCost(vehicle,System.nanoTime()-divtFrom);
''' + ('''  if (vehicle.towedByConnection!=null && divtTick(vehicle)%10==0) System.out.println("DIVT H "+divtTick(vehicle)+" "+vehicle.definition.systemName+" "+hitches.divt(vehicle));
''' if joints else ''))
once(' public static void step(EntityVehicleF_Physics vehicle) {', ''' private static final java.util.Map<EntityVehicleF_Physics,long[]> divtCosts=new java.util.IdentityHashMap<>();
 /** ticks, whole step, ground search, the look under the axles alone, wheels, looks, worst search */
 private static void divtCost(EntityVehicleF_Physics v, long step) {
  var sum=divtCosts.computeIfAbsent(v,any->new long[7]);
  RAYS
  sum[0]++; sum[1]+=step;
  if (sum[0]<200) return;
  System.out.println(String.format(java.util.Locale.ROOT,"DIVT C %d %s ticks=%d step=%.1f search=%.1f axles=%.1f worst=%.1f us wheels=%.1f looks=%.1f",
    divtTick(v),v.definition.systemName,sum[0],sum[1]/1e3/sum[0],sum[2]/1e3/sum[0],sum[3]/1e3/sum[0],sum[6]/1e3,(double)sum[4]/sum[0],(double)sum[5]/sum[0]));
  java.util.Arrays.fill(sum,0);
 }
 private static EntityVehicleF_Physics divtFails;
 private static boolean divtHandedBack, divtRenewed;
 private static boolean divtNewBody(EntityVehicleF_Physics v) {
  if (!divtRenewed && !v.world.isClient() && !v.definition.motorized.isTrailer && new java.io.File("qa-newbody").exists()) {
   divtRenewed=true;
   System.out.println(String.format(java.util.Locale.ROOT,"DIVT NEWBODY %d %s from %.4f %.4f %.4f",divtTick(v),v.definition.systemName,v.position.x,v.position.y,v.position.z));
   return true;
  }
  if (divtHandedBack || v.world.isClient() || !new java.io.File("qa-handback").exists() || v.definition.motorized.isTrailer) return false;
  divtHandedBack=true; divtFails=v;
  System.out.println(String.format(java.util.Locale.ROOT,"DIVT HANDBACK %d %s from %.4f %.4f %.4f",divtTick(v),v.definition.systemName,v.position.x,v.position.y,v.position.z));
  return true;
 }
 public static void step(EntityVehicleF_Physics vehicle) {'''.replace('RAYS', '''sum[2]+=TireRays.divtAll; sum[3]+=TireRays.divtAxles; sum[4]+=TireRays.divtWheels; sum[5]+=TireRays.divtLooks; sum[6]=Math.max(sum[6],TireRays.divtAll);
  TireRays.divtAll=TireRays.divtAxles=TireRays.divtWheels=TireRays.divtLooks=0;''' if rays else ''))
once('instanceof Body existingBody && (existingBody.chassisBoundsChanged(v)', 'instanceof Body existingBody && (existingBody.chassisBoundsChanged(v) || divtNewBody(v)')
once('  boolean alreadyActive = registry.isActive(v);\n', '''  if (divtFails==v && registry.get(v)==null) { divtFails=null; brokenDefinitions.add(definition);
   System.out.println(String.format(java.util.Locale.ROOT,"DIVT HANDBACK new body due at %.4f %.4f %.4f, none made",v.position.x,v.position.y,v.position.z)); return deactivate(v); }
  boolean alreadyActive = registry.isActive(v);
''')
a = '   System.out.println("DIVT L "+level.getServer().getTickCount()+" - remove body=#"+divtNumber'
once(a, a + '+" players="+level.players().size()+" loaded="+level.isLoaded(net.minecraft.core.BlockPos.containing(box.getPose().position().x(),box.getPose().position().y(),box.getPose().position().z()))')
lift = '  private static double liftOutOfGround('
if lift in s:
    head = s[s.index(lift):s.index('{', s.index(lift)) + 1]
    once(head, '''  private static int divtLifts, divtPieces; private static long divtFetch;
''' + head + '''
   divtPieces=0; divtFetch=0; long from=System.nanoTime();
   if (System.getenv("DIVT_NOLIFT")!=null && divtLifts>=5) { System.out.println("DIVT LIFT "+divtTick(v)+" none looked for"); return 0; }
   double lifted=divtLift(level,v,q,oldUnderside,min,max);
   long whole=System.nanoTime()-from;
   System.out.println(String.format(java.util.Locale.ROOT,"DIVT LIFT %d no=%d %s us=%.1f fetching=%.1f pieces=%d lift=%.4f size=%.2fx%.2fx%.2f",
     divtTick(v),++divtLifts,v.definition.systemName,whole/1e3,divtFetch/1e3,divtPieces,lifted,max.x-min.x,max.y-min.y,max.z-min.z));
   return lifted;
  }
''' + head.replace('liftOutOfGround', 'divtLift'))
    once('   List<HullSweep.Piece> pieces=new ArrayList<>();\n', '   long divtFrom=System.nanoTime(); List<HullSweep.Piece> pieces=new ArrayList<>();\n')
    a = s.index('   return pieces;\n', s.index('long divtFrom=System.nanoTime(); List<HullSweep.Piece>'))
    s = s[:a] + '   divtPieces+=pieces.size(); divtFetch+=System.nanoTime()-divtFrom;\n' + s[a:]
open(p, 'w').write(s)

if rays:
    p = HERE + 'TireRays.java'
    s = open(p).read()
    a = ' static Contact find(BlockGetter level, Vector3dc anchor, Vector3dc up, Vector3dc rolls, double radius, double hanging, double search) {\n'
    once(a, ' static long divtAll, divtAxles, divtWheels, divtLooks;\n' + a + '''  boolean first=divtWheels%2==0; // whichever comes second finds the blocks already at hand, so they take turns
  long looks=divtLooks, one=System.nanoTime(); if (first) down(level, anchor, up, search); long two=System.nanoTime();
  divtLooks=looks; var found=divtFind(level,anchor,up,rolls,radius,hanging,search); long three=System.nanoTime();
  looks=divtLooks; if (!first) down(level, anchor, up, search); long four=System.nanoTime(); divtLooks=looks;
  divtAxles+=two-one+four-three; divtAll+=three-two; divtWheels++;
  return found;
 }
''' + a.replace(' find(', ' divtFind('))
    once('  Vector3d to = new Vector3d(from).fma(-length, up);\n', '  divtLooks++;\n  Vector3d to = new Vector3d(from).fma(-length, up);\n')
    open(p, 'w').write(s)
