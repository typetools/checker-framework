// A parameter that overrides @NotOwningCollection and @OwningCollection parameters is
// @NotOwningCollection, the least upper bound, whichever overridden method the checker visits
// first.

import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class InheritedParameterFromTwoParents {

  interface Borrows {
    void accept(@NotOwningCollection List<Resource> list);
  }

  interface Takes {
    void accept(@OwningCollection List<Resource> list);
  }

  static class BorrowsFirst implements Borrows, Takes {
    @Override
    // :: error: owningcollection.override.param
    public void accept(List<Resource> list) {}
  }

  static class TakesFirst implements Takes, Borrows {
    @Override
    // :: error: owningcollection.override.param
    public void accept(List<Resource> list) {}
  }
}
