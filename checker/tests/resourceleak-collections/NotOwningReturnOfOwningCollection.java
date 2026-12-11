// @NotOwning on a return type concerns the obligation of the returned object itself.  The
// collection ownership qualifier of the return type determines whether the obligations of the
// elements transfer to the caller, as for a parameter.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class NotOwningReturnOfOwningCollection {

  static @NotOwning @OwningCollection List<Resource> make() {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    return list;
  }

  void dispose() {
    List<Resource> list = make();
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void leak() {
    // :: error: unfulfilled.collection.obligations
    List<Resource> list = make();
  }
}
