import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects an object might change the value of a stored call whose receiver might
// be that object.
public class SideEffectsOnlyAliasedCallReceiver {

  static class Box {
    @Nullable Object item;

    @Pure
    @Nullable Object get() {
      return item;
    }

    @Pure
    @Nullable Object lookup(String key) {
      return key.isEmpty() ? null : item;
    }
  }

  static class Other {
    @Nullable Object item;

    @Pure
    @Nullable Object find(Box key) {
      return key.item;
    }
  }

  @SideEffectsOnly("#1")
  static void touch(String s) {}

  @SideEffectsOnly("#1")
  static void clear(Box b) {
    b.item = null;
  }

  @SideEffectsOnly("#1")
  static void clearOther(Other o) {
    o.item = null;
  }

  void aliasedReceiver(Box a, Box b) {
    if (a.get() != null) {
      clear(b);
      // :: error: [dereference.of.nullable]
      a.get().toString();
    }
  }

  void unrelatedReceiver(Box a, Other o) {
    if (a.get() != null) {
      clearOther(o);
      a.get().toString();
    }
  }

  // `key` and `otherKey` might be the same object, but a String is immutable, so `touch` cannot
  // change the value of `a.lookup(key)`.
  void immutableArgument(Box a, String key, String otherKey) {
    if (a.lookup(key) != null) {
      touch(otherKey);
      a.lookup(key).toString();
    }
  }

  // `key` might be `b`, which `clear` modifies.
  void aliasedMutableArgument(Other o, Box key, Box b) {
    if (o.find(key) != null) {
      clear(b);
      // :: error: [dereference.of.nullable]
      o.find(key).toString();
    }
  }
}
