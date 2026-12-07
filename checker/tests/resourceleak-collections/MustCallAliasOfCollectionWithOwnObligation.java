// A @MustCallAlias alias of a collection can satisfy the collection's own obligation, but a
// disposal loop over the alias does not dispose of the collection's elements.

import java.util.AbstractList;
import java.util.ArrayList;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class MustCallAliasOfCollectionWithOwnObligation {

  @InheritableMustCall("shutdown")
  static class ShutdownList<E extends @MustCallUnknown Object> extends ArrayList<E> {
    void shutdown() {}
  }

  static @OwningCollection ShutdownList<Resource> make() {
    ShutdownList<Resource> list = new ShutdownList<>();
    list.add(new Resource());
    return list;
  }

  static @MustCallAlias @NotOwningCollection ShutdownList<Resource> same(
      @MustCallAlias ShutdownList<Resource> list) {
    return list;
  }

  void shutdownThroughAlias() {
    ShutdownList<Resource> list = make();
    ShutdownList<Resource> alias = same(list);
    for (Resource r : list) {
      r.close();
      r.flush();
    }
    // Satisfies the obligation of `list` itself.
    alias.shutdown();
  }

  // Yields only the first element of the wrapped list.
  @InheritableMustCall("shutdown")
  static class FirstOnly extends AbstractList<Resource> {
    final @Owning @NotOwningCollection ShutdownList<Resource> inner;

    @MustCallAlias FirstOnly(@MustCallAlias ShutdownList<Resource> inner) {
      this.inner = inner;
    }

    @Override
    public @NotOwning Resource get(int i) {
      return inner.get(0);
    }

    @Override
    public int size() {
      return inner.isEmpty() ? 0 : 1;
    }

    @EnsuresCalledMethods(value = "this.inner", methods = "shutdown")
    void shutdown() {
      inner.shutdown();
    }
  }

  void loopOverWrapper() {
    // :: error: unfulfilled.collection.obligations
    ShutdownList<Resource> list = make();
    FirstOnly firstOnly = new FirstOnly(list);
    // Does not dispose of the elements of `list`.
    for (Resource r : firstOnly) {
      r.close();
      r.flush();
    }
    firstOnly.shutdown();
  }
}
