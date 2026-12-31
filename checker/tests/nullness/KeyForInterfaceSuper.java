// `I.super.map()` and `J.super.map()` call different methods, which might return different maps, so
// a key for one map is not a key for the other.
// The KeyFor hierarchy compares map expressions as strings, so the two must print differently.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.dataflow.qual.Pure;

public class KeyForInterfaceSuper {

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

    static @KeyFor("#1") String keyOf(Map<String, Object> m) {
      return m.keySet().iterator().next();
    }

    Object differentInterface() {
      // :: error: (return)
      return J.super.map().get(keyOf(I.super.map()));
    }

    void keyForSameInterfaceMap() {
      I.super.map().get(keyOf(I.super.map())).toString();
    }

    void keyForInterfaceMapNotOwnMap() {
      // :: error: (dereference.of.nullable)
      this.map().get(keyOf(J.super.map())).toString();
    }

    void containsKey(String k) {
      if (I.super.map().containsKey(k)) {
        I.super.map().get(k).toString();
        // :: error: (dereference.of.nullable)
        J.super.map().get(k).toString();
      }
    }
  }

  interface PickInterface {
    Map<String, Object> PICK_MAP = new HashMap<>();

    @Pure
    default Map<String, Object> pick(String selector) {
      return PICK_MAP;
    }
  }

  static class PickParent {
    Map<String, Object> parentMap = new HashMap<>();

    @Pure
    public Map<String, Object> pick(Object selector) {
      return parentMap;
    }
  }

  // `PickInterface.super.pick("s")` invokes `PickInterface.pick(String)`, even though the
  // superclass declares an applicable method `pick(Object)`.
  static class PickChild extends PickParent implements PickInterface {
    void keyForSameInterfaceMap() {
      PickInterface.super.pick("s").get(C.keyOf(PickInterface.super.pick("s"))).toString();
    }
  }

  interface ObjectPickInterface {
    Map<String, Object> OBJECT_PICK_MAP = new HashMap<>();

    @Pure
    default Map<String, Object> pick(Object selector) {
      return OBJECT_PICK_MAP;
    }
  }

  static class ObjectPickParent implements ObjectPickInterface {
    Map<String, Object> parentMap = new HashMap<>();

    @Pure
    public Map<String, Object> pick(String selector) {
      return parentMap;
    }

    void requireInterfaceKey(@KeyFor("ObjectPickInterface.super.pick(\"s\")") String k) {}

    void requireParentKey(@KeyFor("this.pick(\"s\")") String k) {}
  }

  // At a call in this class, `ObjectPickInterface.super.pick("s")` in a contract of
  // `ObjectPickParent` denotes a call of `ObjectPickInterface.pick(Object)`, even though the
  // superclass of this class implements `ObjectPickInterface` and declares a more specific method
  // `pick(String)`.
  static class ObjectPickChild extends ObjectPickParent {
    void passInterfaceKey(@KeyFor("ObjectPickInterface.super.pick(\"s\")") String k) {
      requireInterfaceKey(k);
      // :: error: [argument]
      requireParentKey(k);
    }
  }
}
