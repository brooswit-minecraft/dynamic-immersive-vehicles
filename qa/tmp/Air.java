import com.google.gson.*; import com.google.gson.stream.*; import java.io.*; import java.nio.file.*; import java.util.*; import java.util.zip.*;
public class Air {
 static double num(JsonElement e){ try { return e.getAsDouble(); } catch(Exception x){ return 0; } }
 static JsonArray arr(JsonObject o,String k){ return o.has(k)&&o.get(k).isJsonArray()?o.getAsJsonArray(k):new JsonArray(); }
 static JsonObject read(ZipFile z, ZipEntry e) throws Exception { var r=new JsonReader(new InputStreamReader(z.getInputStream(e),"UTF-8")); r.setLenient(true); return JsonParser.parseReader(r).getAsJsonObject(); }
 public static void main(String[] a) throws Exception {
  Map<String,JsonObject> ground=new HashMap<>(); List<Object[]> veh=new ArrayList<>(); int bad=0,all=0;
  for (var f : new File(a[0]).listFiles((d,n)->n.endsWith(".jar"))) { var z=new ZipFile(f);
   for (var e : Collections.list(z.entries())) { String n=e.getName(); if(!n.endsWith(".json")||!n.contains("jsondefs")) continue;
    try { var o=read(z,e); String s=n.substring(n.lastIndexOf('/')+1).replace(".json","");
     if (o.has("ground")) ground.put(s,o.getAsJsonObject("ground"));
     if (o.has("motorized")) { all++; veh.add(new Object[]{f.getName(),s,o}); }
    } catch(Exception x){ if(n.contains("vehicle")) { bad++; System.out.println("BADAIR "+n+" "+String.valueOf(x.getMessage()).split("\n")[0]); } } } }
  System.out.println("AIRCOUNT vehicles="+all+" unreadable="+bad+" groundparts="+ground.size());
  for (var v : veh) { var o=(JsonObject)v[2]; var m=o.getAsJsonObject("motorized"); boolean air=false, prop=false; var slots=new StringBuilder();
   String nm=v[1].toString(); if(nm.contains("aurornis")||nm.contains("heli")||nm.contains("comanche")||nm.contains("mc172")) { System.out.println("KEYS "+nm+" top="+o.keySet()+" mot="+m.keySet()+" general="+(o.has("general")?o.getAsJsonObject("general").keySet():"")); for (String k : m.keySet()) if (k.toLowerCase().contains("air")||k.toLowerCase().contains("blimp")) System.out.println("  "+k+"="+m.get(k)); }
   for (String k : new String[]{"isAircraft","isBlimp"}) air|=m.has(k)&&m.get(k).getAsBoolean();
   double x0=9,x1=-9,y0=99,y1=-99,z0=99,z1=-99;
   for (var g : arr(o,"collisionGroups")) for (var c : arr(g.getAsJsonObject(),"collisions")) { var b=c.getAsJsonObject(); var p=arr(b,"pos"); double w=num(b.get("width"))/2,h=num(b.get("height"))/2;
     x0=Math.min(x0,num(p.get(0))-w);x1=Math.max(x1,num(p.get(0))+w);y0=Math.min(y0,num(p.get(1))-h);y1=Math.max(y1,num(p.get(1))+h);z0=Math.min(z0,num(p.get(2))-w);z1=Math.max(z1,num(p.get(2))+w);}
   for (var s : arr(o,"parts")) { var b=s.getAsJsonObject(); String t=b.has("types")?b.get("types").toString():""; if(t.contains("propeller")||t.contains("rotor")) prop=true;
     if(!t.matches(".*\"(ground|engine|propeller|rotor|pontoon|gear|landing).*")) continue; var p=arr(b,"pos"); String d=b.has("defaultPart")?b.get("defaultPart").getAsString():""; d=d.substring(d.indexOf(':')+1); var gr=ground.get(d);
     slots.append(String.format(" (%.2f %.2f %.2f %s%s%s%s)",num(p.get(0)),num(p.get(1)),num(p.get(2)),t.length()>30?t.substring(0,30):t,b.has("turnsWithSteer")?" steer":"",b.has("activeAnimations")?" sw":"",gr==null?" def="+d:" h="+gr.get("height")+(gr.has("isWheel")?" wheel":"")+(gr.has("isTread")?" tread":"")+(gr.has("canFloat")?" float":""))); }
   air|=m.has("wingArea")||m.has("wingSpan")||m.has("tailDistance"); if (!air && !(prop && slots.indexOf("rotor")>=0)) continue;
   System.out.printf("AIR %s %s air=%s heli? box x[%.2f %.2f] y[%.2f %.2f] z[%.2f %.2f] mass=%s span=%s area=%s tail=%s drag=%s%s%n",v[0].toString().substring(0,12),v[1],air,x0,x1,y0,y1,z0,z1,m.get("emptyMass"),m.get("wingSpan"),m.get("wingArea"),m.get("tailDistance"),m.get("dragCoefficient"),slots.length()>1500?slots.substring(0,1500):slots); }
 }
}
