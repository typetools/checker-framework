// A @MustCallAlias method's result is an alias of every obligation of the argument: here, both the
// collection's own obligation and the obligations of its elements.

import java.util.ArrayList;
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
    alias.shutdown();
  }
}
