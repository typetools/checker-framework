// A call that inserts into an owning collection is illegal if an argument reassigns the receiver
// variable.  The call inserts into the collection that the receiver referred to before the
// reassignment, which no variable refers to afterward.

import java.util.ArrayList;
import java.util.List;

class CollectionMutatorOwningReceiverReassignedInArgument {

  static Resource make(int n) {
    return new Resource();
  }

  void reassignReceiverInArgument() {
    List<Resource> a = new ArrayList<>();
    List<Resource> b = new ArrayList<>();
    // :: error: collection.mutator.receiver.reassigned
    a.add(make((a = b).size()));
    for (Resource r : a) {
      r.close();
      r.flush();
    }
  }

  void selfAssignReceiverInArgument() {
    List<Resource> a = new ArrayList<>();
    a.add(make((a = a).size()));
    for (Resource r : a) {
      r.close();
      r.flush();
    }
  }
}
