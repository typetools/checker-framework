// A method that overrides methods that return @NotOwningCollection and @OwningCollection returns
// @OwningCollection, whichever overridden method the checker visits first.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class InheritedReturnFromTwoParents {

  interface Borrowed {
    @NotOwningCollection
    List<Resource> get();
  }

  interface Owned {
    @OwningCollection
    List<Resource> get();
  }

  static class BorrowedFirst implements Borrowed, Owned {
    @Override
    // :: error: owningcollection.override.return
    public List<Resource> get() {
      List<Resource> list = new ArrayList<>();
      list.add(new Resource());
      return list;
    }
  }

  static class OwnedFirst implements Owned, Borrowed {
    @Override
    // :: error: owningcollection.override.return
    public List<Resource> get() {
      List<Resource> list = new ArrayList<>();
      list.add(new Resource());
      return list;
    }
  }
}
