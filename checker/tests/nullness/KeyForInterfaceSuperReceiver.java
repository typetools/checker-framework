// `I.super.map()` and `J.super.map()` invoke different methods, which can return different maps.
// So a key that is in the map that `I.super.map()` returns need not be in the one that
// `J.super.map()` returns.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.dataflow.qual.Pure;

public class KeyForInterfaceSuperReceiver {

  interface I {
    Map<String, Object> I_MAP = new HashMap<>();

    @Pure
    default Map<String, Object> map() {
      return I_MAP;
    }
  }

  interface J {
    Map<String, Object> J_MAP = new HashMap<>();

    @Pure
    default Map<String, Object> map() {
      return J_MAP;
    }
  }

  static class C implements I, J {
    @Override
    @Pure
    public Map<String, Object> map() {
      return I.super.map();
    }

    void test(String k) {
      if (I.super.map().containsKey(k)) {
        I.super.map().get(k).toString();
        // :: error: (dereference.of.nullable)
        J.super.map().get(k).toString();
      }
    }
  }
}
