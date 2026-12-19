// A call to a `@CreatesMustCallFor` method is illegal if an argument reassigns the variable that
// holds a target collection after the target is evaluated.  The callee might insert into the
// collection that the variable referred to before the reassignment, which no variable refers to
// afterward.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CreatesMustCallForTargetReassignedInArgument {

  static class Bag extends ArrayList<Resource> {
    @CreatesMustCallFor("this")
    void refill(int n) {}
  }

  @CreatesMustCallFor("#1")
  static void refill(List<Resource> list, int n) {}

  static void dispose(@OwningCollection List<Resource> list) {
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void argumentReassigned() {
    List<Resource> xs = new ArrayList<>();
    // :: error: collection.mutator.receiver.reassigned
    refill(xs, (xs = new ArrayList<>()).size());
    dispose(xs);
  }

  void argumentSelfAssigned() {
    List<Resource> xs = new ArrayList<>();
    refill(xs, (xs = xs).size());
    dispose(xs);
  }

  void receiverReassigned() {
    Bag bag = new Bag();
    // :: error: collection.mutator.receiver.reassigned
    bag.refill((bag = new Bag()).size());
    dispose(bag);
  }
}
