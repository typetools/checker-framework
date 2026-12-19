// `I.super.map()` and `J.super.map()`, for interfaces `I` and `J`, are calls of different methods,
// so a key for the map that one of them returns is not a key for the map that the other returns.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.dataflow.qual.Pure;

public class KeyForInterfaceSuper {

  static final Map<String, Object> I_MAP = new HashMap<>();
  static final Map<String, Object> J_MAP = new HashMap<>();

  interface I {
    @Pure
    default Map<String, Object> map() {
      return I_MAP;
    }
  }

  interface J {
    @Pure
    default Map<String, Object> map() {
      return J_MAP;
    }
  }

  static @KeyFor("#1") String keyOf(Map<String, Object> m) {
    for (String k : m.keySet()) {
      return k;
    }
    throw new Error();
  }

  static class C implements I, J {
    @Override
    @Pure
    public Map<String, Object> map() {
      return I_MAP;
    }

    void keyForOtherInterfaceMap() {
      // :: error: (dereference.of.nullable)
      J.super.map().get(keyOf(I.super.map())).toString();
    }

    void keyForSameInterfaceMap() {
      I.super.map().get(keyOf(I.super.map())).toString();
    }

    void keyForInterfaceMapNotOwnMap() {
      // :: error: (dereference.of.nullable)
      this.map().get(keyOf(J.super.map())).toString();
    }
  }
}
