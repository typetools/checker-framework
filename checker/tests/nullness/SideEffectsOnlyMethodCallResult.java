// A call to a method that side-effects what a method call returns discards the refinement of
// whatever the called method might return: anything that the called method's receiver, its
// arguments, or a static field reach.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyMethodCallResult {

  static class Box {
    @Nullable Object content;
  }

  static class Holder {
    Box box = new Box();

    @Pure
    Box get() {
      return box;
    }

    @Pure
    Box pick(Box b) {
      return b;
    }

    @SideEffectsOnly("this.get()")
    void clearGet() {
      get().content = null;
    }

    @SideEffectsOnly("this.pick(#1)")
    void clearPick(Box b) {
      pick(b).content = null;
    }

    @Pure
    Box lookup(String key) {
      return box;
    }

    @SideEffectsOnly("this.lookup(#1)")
    void clearLookup(String key) {
      lookup(key).content = null;
    }

    @Pure
    Box pickAny(Box... boxes) {
      return boxes[0];
    }

    @SideEffectsOnly("this.pickAny(#1)")
    void clearPickAny(Box... boxes) {
      pickAny(boxes).content = null;
    }

    static Box shared = new Box();

    // Not side-effect-free, so it might return any object, such as the value of a static field.
    @Deterministic
    Box getShared() {
      return shared;
    }

    // The checker rejects this annotation only when it checks purity annotations, which this test
    // does.  Without that checking, the checker accepts the annotation, so a call to
    // `clearShared()` must still discard the refinement of what `getShared()` might return.
    @SideEffectsOnly("this.getShared()")
    // :: error: (purity.impure.sideeffectsonly)
    void clearShared() {
      getShared().content = null;
    }

    static Box global = new Box();

    @Pure
    Box getGlobal() {
      return global;
    }

    @SideEffectsOnly("this.getGlobal()")
    void clearGlobal() {
      getGlobal().content = null;
    }

    // `getGlobal()` returns `global`, which neither its receiver nor its arguments reach.
    void staticFieldResult() {
      if (global.content != null) {
        clearGlobal();
        // :: error: (dereference.of.nullable)
        global.content.toString();
      }
    }

    // `get()` returns `box`.
    void backingField() {
      box.content = new Object();
      clearGet();
      // :: error: (dereference.of.nullable)
      box.content.toString();
    }

    @Nullable String label;

    @SideEffectsOnly("this.get().content")
    void clearGetContent() {
      get().content = null;
    }

    // The callee writes only field `content` of whatever `get()` returns, so it cannot change
    // `label`, though `get()` might return an object that `this` reaches.
    void labelSurvivesClearGetContent() {
      if (label != null) {
        box.content = new Object();
        clearGetContent();
        label.length();
        // :: error: (dereference.of.nullable)
        box.content.toString();
      }
    }
  }

  static class Base {
    @Pure
    final Box pickFinal(Box b) {
      return b;
    }
  }

  static class Sub extends Base {
    @SideEffectsOnly("super.pickFinal(#1)")
    void clearPickFinal(Box b) {
      super.pickFinal(b).content = null;
    }
  }

  static class Util {
    static @Nullable String name;

    @Pure
    static Box identity(Box b) {
      return b;
    }

    @SideEffectsOnly("Util.identity(#1)")
    static void clearIdentity(Box b) {
      identity(b).content = null;
    }
  }

  static class Caller {
    static int index = 0;

    // Reading the `int` field `index` dereferences no object, so clearing whatever
    // `h.getGlobal()` returns cannot change `values[index]`.
    void primitiveStaticFieldIndex(Holder h, @Nullable Object[] values) {
      if (values[index] != null) {
        h.clearGlobal();
        values[index].toString();
      }
    }

    // The receiver of the static method `identity` is a class name, which reaches no object, so
    // clearing whatever `Util.identity(b)` returns cannot change `Util.name`.
    void staticCallReceiver(Box b) {
      if (Util.name != null) {
        Util.clearIdentity(b);
        Util.name.length();
      }
    }

    // `Util.identity(b)` returns `b`.
    void staticCallArgument(Box b) {
      b.content = new Object();
      Util.clearIdentity(b);
      // :: error: (dereference.of.nullable)
      b.content.toString();
    }

    // `pick(b)` returns `b`.
    void argument(Holder h, Box b) {
      b.content = new Object();
      h.clearPick(b);
      // :: error: (dereference.of.nullable)
      b.content.toString();
    }

    // `pickFinal(b)` returns `b`.
    void finalSuperArgument(Sub s, Box b) {
      b.content = new Object();
      s.clearPickFinal(b);
      // :: error: (dereference.of.nullable)
      b.content.toString();
    }

    // `pickAny(b, c)` returns `b` or `c`.
    void varargsArgument(Holder h, Box b, Box c) {
      b.content = new Object();
      h.clearPickAny(b, c);
      // :: error: (dereference.of.nullable)
      b.content.toString();
    }

    // `getShared()` returns `Holder.shared`, which neither `h` nor any argument reaches.
    void notSideEffectFree(Holder h) {
      Holder.shared.content = new Object();
      h.clearShared();
      // :: error: (dereference.of.nullable)
      Holder.shared.content.toString();
    }

    @Nullable String name;

    // A `String` reaches no mutable object, so clearing whatever `lookup(name)` returns cannot
    // change `name`.
    void immutableArgument(Holder h) {
      if (name != null) {
        h.clearLookup(name);
        name.length();
      }
    }

    // The called method reaches neither `local` nor anything that `local` reaches.
    void unrelated(Holder h) {
      Box local = new Box();
      local.content = new Object();
      h.clearGet();
      local.content.toString();
    }
  }
}
