// At a call that passes several arguments to a varargs formal parameter, a `@SideEffectsOnly`
// annotation that lists an element of the parameter side-effects the corresponding argument.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyVarargs {

  static class Box {
    @Nullable Object content;
    @Nullable String name;
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirst(Box... boxes) {
    boxes[0].content = null;
  }

  void clearsArgument(Box b, Box other) {
    b.content = new Object();
    clearFirst(b, other);
    // :: error: (dereference.of.nullable)
    b.content.toString();
  }

  // `other` might be `b`.
  void clearsAliasOfArgument(Box b, Box other) {
    b.content = new Object();
    clearFirst(other, b);
    // :: error: (dereference.of.nullable)
    b.content.toString();
  }

  @SideEffectsOnly("#1[0]")
  static void modifyFirst(@Nullable Object... objects) {
    objects[0] = null;
  }

  // No object is both a String and a Box.
  void doesNotClearOtherArgument(Box b, String s) {
    b.content = new Object();
    modifyFirst(s, b);
    b.content.toString();
    modifyFirst(b, s);
    // :: error: (dereference.of.nullable)
    b.content.toString();
  }

  // The call assigns to an element of the array that the call site creates, not to `b.name`.
  void doesNotAssignArgument(Box b) {
    b.name = "hello";
    modifyFirst(b.name, b);
    b.name.toString();
  }
}
