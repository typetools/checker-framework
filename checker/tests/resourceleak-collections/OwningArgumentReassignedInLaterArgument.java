// Java evaluates the arguments of a call from left to right, so in `take(x, (x = replacement)...)`
// the owning parameter receives the collection that `x` referred to before the reassignment.  The
// call must not take ownership of `replacement`'s collection, which still has an obligation.

import java.io.IOException;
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

  static void takeOrThrow(@OwningCollection List<Resource> list, int unused) throws IOException {
    take(list, unused);
  }

  // A callee that throws leaves the elements of the collection it received with the caller.
  void reassignedInLaterArgumentAndThrows() throws IOException {
    List<Resource> x = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    takeOrThrow(x, (x = new ArrayList<>()).size());
  }

  // `take` disposes of the resource in the collection that `x` referred to before the
  // reassignment.  The first error is a false positive:  because a later argument reassigns `x`,
  // the checker does not transfer ownership of that collection to `take`, and the reassignment
  // overwrites the only reference to it.
  void nonemptyReassignedInLaterArgument() {
    List<Resource> x = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    x.add(new Resource());
    List<Resource> replacement = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    replacement.add(new Resource());
    take(x, (x = replacement).size());
  }

  static void takeTwo(
      @OwningCollection List<Resource> first, @OwningCollection List<Resource> second, int unused) {
    for (Resource r : first) {
      r.close();
      r.flush();
    }
    for (Resource r : second) {
      r.close();
      r.flush();
    }
  }

  // Both owning parameters receive the collection that `x` referred to before the reassignment, so
  // the call would give that collection two owners.
  void passedTwiceAndReassignedInLaterArgument() {
    List<Resource> x = new ArrayList<>();
    List<Resource> replacement = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    replacement.add(new Resource());
    // :: error: transfer.owningcollection.multiple
    takeTwo(x, x, (x = replacement).size());
  }

  static void takeFirstAndThird(
      @OwningCollection List<Resource> first, int unused, @OwningCollection List<Resource> third) {
    for (Resource r : first) {
      r.close();
      r.flush();
    }
    for (Resource r : third) {
      r.close();
      r.flush();
    }
  }

  // The first owning parameter receives the collection that `x` referred to before the
  // reassignment, and the third receives `replacement`'s collection, so each collection has one
  // owner.
  void passedBeforeAndAfterReassignment() {
    List<Resource> x = new ArrayList<>();
    List<Resource> replacement = new ArrayList<>();
    replacement.add(new Resource());
    takeFirstAndThird(x, (x = replacement).size(), x);
  }

  // Both owning parameters receive the collection that `x` refers to before the reassignment.
  void passedTwiceBeforeReassignment() {
    List<Resource> x = new ArrayList<>();
    List<Resource> replacement = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    replacement.add(new Resource());
    // :: error: transfer.owningcollection.multiple
    takeFirstAndThird(x, x.size(), x);
    x = replacement;
  }

  // A self-assignment does not change the collection that `x` refers to, so `take` takes ownership
  // of it.
  void selfAssignedInLaterArgument() {
    List<Resource> x = new ArrayList<>();
    x.add(new Resource());
    take(x, (x = x).size());
  }

  static class Bag extends ArrayList<Resource> {
    @CreatesCollectionObligation(element = "#1")
    void insert(Resource r, int unused) {
      add(r);
    }
  }

  // `bag` receives the resource that `x` referred to before the reassignment, so the insertion
  // does not discharge the obligation of the resource that `x` refers to afterward.
  void insertReassignedInLaterArgument(Resource saved) {
    Bag bag = new Bag();
    Resource x = saved;
    // :: error: required.method.not.called
    bag.insert(x, (x = new Resource()).hashCode());
    for (Resource r : bag) {
      r.close();
      r.flush();
    }
  }
}
