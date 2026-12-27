"""Only for a throwaway drive, last of the patches. While a file qa-try is there, every body tells its place and speed every
tick (DIVT T). It changes nothing about how they drive."""
HERE = 'src/main/java/io/github/brooswitminecraft/div/'


def change(name, *pairs):
    s = open(HERE + name).read()
    for a, b in pairs:
        assert s.count(a) == 1, (name, s.count(a), a)
        s = s.replace(a, b)
    open(HERE + name, 'w').write(s)


change('PhysicsBridge.java', ('   Vector3d workingVelocity=new Vector3d(comVelocity), workingAngular=new Vector3d(angular);', '''   var divtTry=new java.io.File("qa-try");
   if (divtTry.exists()) {
    System.out.println(String.format(java.util.Locale.ROOT,"DIVT T %d %s %s %s at %.5f %.5f %.5f v %.5f %.5f %.5f w %.5f nose %.5f load %.1f two=%b",level.getServer().getTickCount(),v.definition.systemName,
      io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.gravityAhead(new Vector3d(0,1,0),1).y,io.github.brooswitminecraft.div.experimental.MultiContactFrictionSolver.HITCH_SHARE,
      pose.position().x(),pose.position().y(),pose.position().z(),comVelocity.x,comVelocity.y,comVelocity.z,angular.x,bodyForward.y,hitchLoad.now(),twoBodyActive));
   }
   Vector3d workingVelocity=new Vector3d(comVelocity), workingAngular=new Vector3d(angular);'''))
