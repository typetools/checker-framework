// A call that inserts into an owning collection is illegal if an argument reassigns the receiver
// variable.  The call inserts into the collection that the receiver referred to before the
// reassignment, which no variable refers to afterward.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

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

  // The body of a method of an anonymous class runs only when the method is invoked, so the
  // argument does not reassign the receiver.
  @InheritableMustCall("close")
  static class Holder {
    @OwningCollection List<Resource> items = new ArrayList<>();

    @CreatesMustCallFor("this")
    void addAnonymousResource() {
      items.add(
          new Resource() {
            @CreatesMustCallFor("Holder.this")
            void reset() {
              // :: error: unfulfilled.collection.obligations
              items = new ArrayList<>();
            }
          });
    }

    static Resource makeWithCallback(Runnable callback) {
      return new Resource();
    }

    // The body of a lambda runs only when the lambda is invoked, so the argument does not reassign
    // the receiver.
    @CreatesMustCallFor("this")
    void addResourceWithCallback() {
      items.add(
          makeWithCallback(() -> {
            // :: error: unfulfilled.collection.obligations
            items = new ArrayList<>();
          }));
    }

    @CollectionFieldDestructor("items")
    public void close() {
      for (Resource r : items) {
        r.close();
        r.flush();
      }
    }
  }
}
