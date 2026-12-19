package packageprivatenext.sub;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import packageprivatenext.base.PackagePrivateNextBase;

// `SafeIterator` does not inherit the package-private `PackagePrivateNextBase.next()`, and
// `SafeIterator.next()` does not override it, so the contract of `PackagePrivateNextBase.next()`
// does not apply to an enhanced `for` loop over `SafeIterator`s.  `SafeIterator.next()` might
// modify `SafeIterator.log`, so the loop does.  If the `@SideEffectFree` contract of
// `PackagePrivateNextBase.next()` applied, then the checker would conclude that the loop modifies
// nothing.
public abstract class SafeIterator extends PackagePrivateNextBase implements Iterator<Object> {

  static List<Object> log = new ArrayList<>();

  @Override
  @Pure
  public boolean hasNext() {
    return false;
  }

  @Override
  @SideEffectsOnly("SafeIterator.log")
  // :: error: (purity.sideeffectsonly.overriding)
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
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : r) {}
  }
}
