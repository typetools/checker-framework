// A lambda whose target is an intersection of an interface whose method is `@SideEffectsOnly` and
// an interface whose method is `@SideEffectFree` must satisfy the `@SideEffectsOnly` annotation,
// too.  The purity check for the `@SideEffectFree` method does not examine the implicit call to
// `close()` in a try-with-resources statement, but the `@SideEffectsOnly` check does.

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

  static class UnannotatedResource implements AutoCloseable {
    @Override
    public void close() {
      counter++;
    }
  }

  static class FreeResource implements AutoCloseable {
    @Override
    @SideEffectFree
    public void close() {}
  }

  static final UnannotatedResource UNANNOTATED = new UnannotatedResource();

  static final FreeResource FREE = new FreeResource();

  void ok() {
    Object o1 =
        (Limited & Free)
            b -> {
              try (FREE) {}
              return "";
            };
    Object o2 =
        (Free & Limited)
            b -> {
              try (FREE) {}
              return "";
            };
  }

  void notOk() {
    Object o1 =
        (Limited & Free)
            b -> {
              // :: error: (purity.unknown.sideeffectsonly)
              try (UNANNOTATED) {}
              return "";
            };
    Object o2 =
        (Free & Limited)
            b -> {
              // :: error: (purity.unknown.sideeffectsonly)
              try (UNANNOTATED) {}
              return "";
            };
  }
}
