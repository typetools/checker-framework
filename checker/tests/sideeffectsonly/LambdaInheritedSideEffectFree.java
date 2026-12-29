// A lambda must satisfy the `@SideEffectsOnly` annotation of its functional interface method even
// if
// that method is also `@SideEffectFree`, which happens if one of the annotations is inherited.  The
// purity check for `@SideEffectFree` does not examine the implicit call to `iterator()` in an
// enhanced `for` loop, but the `@SideEffectsOnly` check does.

import java.util.Iterator;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class LambdaInheritedSideEffectFree {

  static class Box {
    int value;
  }

  interface Free {
    @SideEffectFree
    Object run(Box b);
  }

  /** Declares {@code @SideEffectsOnly} and inherits {@code @SideEffectFree}. */
  interface LimitedAndFree extends Free {
    @Override
    @SideEffectsOnly("#1")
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
    LimitedAndFree f =
        b -> {
          for (String s : FREE) {}
          return "";
        };
  }

  void notOk() {
    LimitedAndFree f1 =
        b -> {
          // :: error: (purity.unknown.sideeffectsonly)
          for (String s : UNANNOTATED) {}
          return "";
        };
    LimitedAndFree f2 =
        b -> {
          // `@SideEffectsOnly("#1")` permits this side effect, but `@SideEffectFree` does not.
          // :: error: (purity.assign.field)
          b.value = 1;
          return "";
        };
  }
}
