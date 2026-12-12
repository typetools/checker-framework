package packageprivatenext.sub;

import java.util.Iterator;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import packageprivatenext.base.PackagePrivateNextBase;

// `SafeIterator` does not inherit the package-private `PackagePrivateNextBase.next()`, and
// `SafeIterator.next()` does not override it, so the contract of `PackagePrivateNextBase.next()`
// does not apply to an enhanced `for` loop over `SafeIterator`s.  If it applied, then the checker
// would report that the loop's side effects are unknown, because `this.backing` is reached through
// the iterator, which no caller can refer to.
public abstract class SafeIterator extends PackagePrivateNextBase implements Iterator<Object> {

  @Override
  @Pure
  public boolean hasNext() {
    return false;
  }

  @Override
  @SideEffectsOnly("this")
  public Object next() {
    throw new java.util.NoSuchElementException();
  }

  abstract static class Source<I extends Iterator<Object>> implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  @SideEffectsOnly("this")
  void enhancedForOverSafeIterator(Source<SafeIterator> r) {
    for (Object o : r) {}
  }
}
