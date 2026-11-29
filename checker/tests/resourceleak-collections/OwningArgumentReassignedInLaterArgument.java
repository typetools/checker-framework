// Java evaluates the arguments of a call from left to right, so in `take(x, (x = replacement)...)`
// the owning parameter receives the collection that `x` referred to before the reassignment.  The
// call must not take ownership of `replacement`'s collection, which still has an obligation.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class OwningArgumentReassignedInLaterArgument {

  static void take(@OwningCollection List<Resource> list, int unused) {
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void notReassigned() {
    List<Resource> x = new ArrayList<>();
    List<Resource> replacement = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    replacement.add(new Resource());
    take(x, replacement.size());
  }

  void reassignedInLaterArgument() {
    List<Resource> x = new ArrayList<>();
    List<Resource> replacement = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    replacement.add(new Resource());
    take(x, (x = replacement).size());
  }
}
