// A call that inserts into an owning collection is illegal if an argument reassigns a receiver of
// the collection expression, as `holder` in `holder.items`.  The call inserts into the collection
// of the object that `holder` referred to before the reassignment.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CollectionMutatorReceiverBaseReassigned {

  @InheritableMustCall("close")
  static class Holder {
    @OwningCollection List<Resource> items = new ArrayList<>();

    int index;

    @CollectionFieldDestructor("items")
    public void close() {
      for (Resource r : items) {
        r.close();
        r.flush();
      }
    }
  }

  static Resource make(int n) {
    return new Resource();
  }

  void reassignReceiverBase(Holder holder, Holder replacement) {
    // The checker does not transfer the obligation of the new resource to the collection.
    // :: error: collection.mutator.receiver.reassigned
    // :: error: foreign.owningcollection.field.access
    // :: error: required.method.not.called
    holder.items.add(make((holder = replacement).index));
  }
}
