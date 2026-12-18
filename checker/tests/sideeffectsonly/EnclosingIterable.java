// An implicit or explicit `iterator()` call on an enclosing instance such as `Outer.this`
// side-effects that enclosing instance, not the caller's own `this`.

import java.util.Iterator;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class EnclosingIterable {
  static class Box {
    Object content;
  }

  static class Base {
    Box box = new Box();

    @Pure
    Box get() {
      return box;
    }
  }

  static class Outer extends Base implements Iterable<Object> {
    @Override
    @SideEffectsOnly("super.get()")
    public Iterator<Object> iterator() {
      super.get().content = null;
      return new EmptyIterator();
    }

    class Inner {
      @SideEffectsOnly("this")
      void loop() {
        // :: error: (purity.unknown.sideeffectsonly)
        for (Object o : Outer.this) {}
      }
    }
  }

  static class FinalGetBase {
    Box box = new Box();

    @Pure
    final Box get() {
      return box;
    }
  }

  // `get()` is final, so the callee's `super.get()` is its `this.get()`.  That is still not
  // reached through `Inner`'s own `this`.
  static class FinalGetOuter extends FinalGetBase implements Iterable<Object> {
    @Override
    @SideEffectsOnly("super.get()")
    public Iterator<Object> iterator() {
      super.get().content = null;
      return new EmptyIterator();
    }

    class Inner {
      @SideEffectsOnly("this")
      void loop() {
        // :: error: (purity.unknown.sideeffectsonly)
        for (Object o : FinalGetOuter.this) {}
      }

      @SideEffectsOnly("this")
      void callIterator() {
        // :: error: (purity.unknown.sideeffectsonly)
        FinalGetOuter.this.iterator();
      }

      @SideEffectsOnly("this")
      void callIteratorImplicitReceiver() {
        // :: error: (purity.unknown.sideeffectsonly)
        iterator();
      }
    }
  }

  static class EmptyIterator implements Iterator<Object> {
    @SideEffectFree
    EmptyIterator() {}

    @Override
    @SideEffectsOnly("this")
    public boolean hasNext() {
      return false;
    }

    @Override
    @SideEffectsOnly("this")
    public Object next() {
      throw new UnsupportedOperationException();
    }
  }
}
