// A lambda whose target is an intersection of an interface whose method is `@SideEffectsOnly` and
// an interface whose method is `@SideEffectFree` must satisfy the `@SideEffectsOnly` annotation,
// too.  The purity check for the `@SideEffectFree` method does not examine the implicit call to
// `iterator()` in an enhanced `for` loop, but the `@SideEffectsOnly` check does.

import java.util.Iterator;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class LambdaIntersectionSideEffectFree {

  static class Box {
    int value;
  }

  interface Limited {
    @SideEffectsOnly("#1")
    String run(Box b);
  }

  interface Free {
    @SideEffectFree
    Object run(Box b);
  }

  static int counter;

  // The methods are `@SideEffectFree` so that `iterator()` is the only implicit call in an enhanced
  // `for` loop that might have a side effect.
  static class EmptyIterator implements Iterator<String> {
    @SideEffectFree
    EmptyIterator() {}

    @Override
    @SideEffectFree
    public boolean hasNext() {
      return false;
    }

    @Override
    @SideEffectFree
    public String next() {
      return "";
    }
  }

  static class UnannotatedIterable implements Iterable<String> {
    @Override
    public EmptyIterator iterator() {
      counter++;
      return new EmptyIterator();
    }
  }

  static class FreeIterable implements Iterable<String> {
    @Override
    @SideEffectFree
    public EmptyIterator iterator() {
      return new EmptyIterator();
    }
  }

  static final UnannotatedIterable UNANNOTATED = new UnannotatedIterable();

  static final FreeIterable FREE = new FreeIterable();

  void ok() {
    Object o1 =
        (Limited & Free)
            b -> {
              for (String s : FREE) {}
              return "";
            };
    Object o2 =
        (Free & Limited)
            b -> {
              for (String s : FREE) {}
              return "";
            };
  }

  void notOk() {
    Object o1 =
        (Limited & Free)
            b -> {
              // :: error: (purity.unknown.sideeffectsonly)
              for (String s : UNANNOTATED) {}
              return "";
            };
    Object o2 =
        (Free & Limited)
            b -> {
              // :: error: (purity.unknown.sideeffectsonly)
              for (String s : UNANNOTATED) {}
              return "";
            };
  }
}
