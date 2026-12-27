"""Only for a throwaway drive, last of the patches. A file qa-try holds two numbers: how much of a tick's gravity the brakes
count ahead, and how much of a tick's hitch load. While it's there, every body tells its place and speed every tick (DIVT T)."""
HERE = 'src/main/java/io/github/brooswitminecraft/div/'


def change(name, *pairs):
    s = open(HERE + name).read()
    for a, b in pairs:
        assert s.count(a) == 1, (name, s.count(a), a)
        s = s.replace(a, b)
    open(HERE + name, 'w').write(s)


change('experimental/MultiContactFrictionSolver.java',
       ('  return new Vector3d(gravity).mul(dt*(STEPS_PER_TICK+1)/(2.0*STEPS_PER_TICK));', '  return new Vector3d(gravity).mul(dt*divtAhead);'),
       (' public static Vector3d gravityAhead(', ' public static double divtAhead=.75, divtHitch=1;\n public static Vector3d gravityAhead('))
change('HitchLoad.java', ('.mul(held * dt / hitches.size())', '.mul(held * dt * io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.divtHitch / hitches.size())'))
change('PhysicsBridge.java', ('   Vector3d workingVelocity=new Vector3d(comVelocity), workingAngular=new Vector3d(angular);', '''   var divtTry=new java.io.File("qa-try");
   if (divtTry.exists()) {
    try {
     var said=java.nio.file.Files.readString(divtTry.toPath()).trim().split(" ");
     if (said.length==2) { io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.divtAhead=Double.parseDouble(said[0]); io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.divtHitch=Double.parseDouble(said[1]); }
    } catch (java.io.IOException | NumberFormatException e) { System.out.println("DIVT T unread "+e); }
    System.out.println(String.format(java.util.Locale.ROOT,"DIVT T %d %s %s %s at %.5f %.5f %.5f v %.5f %.5f %.5f w %.5f nose %.5f load %.1f two=%b",level.getServer().getTickCount(),v.definition.systemName,
      io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.divtAhead,io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.divtHitch,
      pose.position().x(),pose.position().y(),pose.position().z(),comVelocity.x,comVelocity.y,comVelocity.z,angular.x,bodyForward.y,hitchLoad.now(),twoBodyActive));
   }
   Vector3d workingVelocity=new Vector3d(comVelocity), workingAngular=new Vector3d(angular);'''))
