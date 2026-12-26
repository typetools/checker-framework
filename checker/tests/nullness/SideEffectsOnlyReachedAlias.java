// A call to a method that side-effects an object, or anything that the object reaches, might change
// a field of an alias of an object that the side-effected object reaches.  The store does not
// discard the refinement of such a field; see the TODO in `CFAbstractStore.mayChangeValue`.  The
// comments "should be an error" mark the errors that the checker misses.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyReachedAlias {

  static class Box {
    @Nullable Object content;
  }

  static class Holder {
    Box box = new Box();
  }

  @SideEffectsOnly("#1")
  static void clearBox(Holder h) {
    h.box.content = null;
  }

  // `h.box.content` contains `h`, so the store discards its refinement.
  void reachedThroughArgument(Holder h) {
    h.box.content = new Object();
    clearBox(h);
    // :: error: (dereference.of.nullable)
    h.box.content.toString();
  }

  // `other` is `h.box`, which `h` reaches.
  void aliasOfReachedObject(Holder h) {
    Box other = h.box;
    other.content = new Object();
    clearBox(h);
    // TODO: should be an error: (dereference.of.nullable)
    other.content.toString();
  }

  // `b` might be `h.box`.
  void parameterMightBeReached(Holder h, Box b) {
    b.content = new Object();
    clearBox(h);
    // TODO: should be an error: (dereference.of.nullable)
    b.content.toString();
  }
}
