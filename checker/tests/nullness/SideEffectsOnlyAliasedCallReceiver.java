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
    @Nullable Object get() {
      return item;
    }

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

  static class Outer {
    final Box inner = new Box();

    Box[] boxes = new Box[] {new Box()};

    @Pure
    Box getInner() {
      return inner;
    }

    @Pure
    static Box innerOf(Outer o) {
      return o.inner;
    }

    @Pure
    @Nullable Object getInnerItem() {
      return inner.item;
    }

    @Pure
    @Nullable Object getElementItem() {
      return boxes[0].item;
    }
  }

  // `a` might be `c`, in which case `clear` modifies the object that `a.getInnerItem()` reads,
  // though no object is both an Outer and a Box.
  void fieldOfAliasedReceiver(Outer a, Outer c) {
    if (a.getInnerItem() != null) {
      clear(c.inner);
      // :: error: [dereference.of.nullable]
      a.getInnerItem().toString();
    }
  }

  // As above, but the call receives the result of a method call.
  void callOnAliasedReceiver(Outer a, Outer c) {
    if (a.getInnerItem() != null) {
      clear(c.getInner());
      // :: error: [dereference.of.nullable]
      a.getInnerItem().toString();
    }
  }

  // As above, but `c` is an argument of the method call.
  void callWithAliasedArgument(Outer a, Outer c) {
    if (a.getInnerItem() != null) {
      clear(Outer.innerOf(c));
      // :: error: [dereference.of.nullable]
      a.getInnerItem().toString();
    }
  }

  // As above, but the call receives an element of an array that a field of `c` holds.
  void elementOfFieldOfAliasedReceiver(Outer a, Outer c) {
    if (a.getElementItem() != null) {
      clear(c.boxes[0]);
      // :: error: [dereference.of.nullable]
      a.getElementItem().toString();
    }
  }

  // No object is both an Other and an Outer, nor both an Other and a Box.
  void fieldOfUnrelatedReceiver(Other o, Outer c) {
    if (o.get() != null) {
      clear(c.inner);
      o.get().toString();
      clear(c.getInner());
      o.get().toString();
      clear(Outer.innerOf(c));
      o.get().toString();
    }
  }

  static class Counter {
    int count;

    @Pure
    @Nullable Object get() {
      return count == 0 ? null : "";
    }
  }

  @SideEffectsOnly("#1.count")
  static void reset(Counter c) {
    c.count = 0;
  }

  // `a` might be `c`.  The call modifies a location that holds a primitive.
  void primitiveFieldOfAliasedReceiver(Counter a, Counter c) {
    if (a.get() != null) {
      reset(c);
      // :: error: [dereference.of.nullable]
      a.get().toString();
    }
  }

  static class Keyed {
    String key = "";

    int count;

    String[] keys = {""};

    @Nullable Object item;

    @Pure
    @Nullable Object get() {
      return item;
    }
  }

  @SideEffectsOnly("#1")
  static void touchInt(int i) {}

  @SideEffectsOnly("#1.key")
  static void setKey(Keyed k) {
    k.key = "new";
  }

  // The call receives an immutable value.  It cannot reassign the field or element that holds the
  // value, so it does not modify `c`, which might be `a`.
  void immutableFieldOfAliasedReceiver(Keyed a, Keyed c) {
    if (a.get() != null) {
      touch(c.key);
      a.get().toString();
      touchInt(c.count);
      a.get().toString();
      touch(c.keys[0]);
      a.get().toString();
    }
  }

  // The call might reassign the field, even though the field holds an immutable value.
  void immutableFieldAsLocation(Keyed a, Keyed c) {
    if (a.get() != null) {
      setKey(c);
      // :: error: [dereference.of.nullable]
      a.get().toString();
    }
  }
}
