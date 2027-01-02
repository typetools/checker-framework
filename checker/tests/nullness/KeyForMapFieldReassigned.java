import java.util.HashMap;

// Assigning a map field discards a refinement that says that another field holds a key for the map,
// even though the two fields are different locations.
public class KeyForMapFieldReassigned {

  static class H extends HashMap<String, String> {
    HashMap<String, String> m = new HashMap<>();
    HashMap<String, String> other = new HashMap<>();
    String k = "";
  }

  static void reassignMap(H x, HashMap<String, String> emptyMap) {
    if (x.m.containsKey(x.k)) {
      x.m = emptyMap;
      // :: error: [dereference.of.nullable]
      x.m.get(x.k).length();
    }
  }

  static void reassignUnrelatedField(H x, HashMap<String, String> emptyMap) {
    if (x.m.containsKey(x.k)) {
      x.other = emptyMap;
      x.m.get(x.k).length();
    }
  }
}
