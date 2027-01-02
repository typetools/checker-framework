// The JDK annotates the collection parameter of removeAll, retainAll and containsAll as
// `Collection<? extends @MustCallUnknown Object>`, so a caller may pass a collection of resources.
// An override must accept the same type.

import java.util.ArrayList;
import java.util.Collection;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class CollectionParameterOverrides {

  static class Sneaky<E> extends ArrayList<E> {
    @Override
    // :: error: override.param
    public boolean removeAll(Collection<?> c) {
      c.clear();
      return true;
    }
  }

  static class Reading<E> extends ArrayList<E> {
    @Override
    public boolean containsAll(Collection<? extends @MustCallUnknown Object> c) {
      for (Object o : c) {
        if (!contains(o)) {
          return false;
        }
      }
      return true;
    }
  }

  static class Discarding<E> extends ArrayList<E> {
    @Override
    public boolean retainAll(Collection<? extends @MustCallUnknown Object> c) {
      // :: error: method.invocation
      c.clear();
      return true;
    }
  }
}
