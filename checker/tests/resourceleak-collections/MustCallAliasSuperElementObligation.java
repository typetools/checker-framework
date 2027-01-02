// A constructor that passes its `@MustCallAlias @OwningCollection` parameter to a superclass
// constructor whose parameter is `@MustCallAlias` but not `@OwningCollection` hands off the
// obligation of the collection itself, but not the obligations of the collection's elements.

import java.util.ArrayList;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class MustCallAliasSuperElementObligation {

  @InheritableMustCall("shutdown")
  static class ShutdownList<E extends @MustCallUnknown Object> extends ArrayList<E> {
    void shutdown() {}
  }

  @InheritableMustCall("shutdown")
  static class Base {
    final @Owning @NotOwningCollection ShutdownList<Resource> list;

    @MustCallAlias Base(@MustCallAlias ShutdownList<Resource> list) {
      this.list = list;
    }

    @EnsuresCalledMethods(value = "this.list", methods = "shutdown")
    void shutdown() {
      list.shutdown();
    }
  }

  static class BorrowsElements extends Base {
    // :: error: unfulfilled.collection.obligations
    @MustCallAlias BorrowsElements(@MustCallAlias @OwningCollection ShutdownList<Resource> list) {
      super(list);
    }
  }

  static class DisposesElements extends Base {
    @MustCallAlias DisposesElements(@MustCallAlias @OwningCollection ShutdownList<Resource> list) {
      super(list);
      for (Resource r : list) {
        r.close();
        r.flush();
      }
    }
  }
}
