// An enhanced `for` loop is not a disposal loop if its body calls a side-effecting method whose
// receiver or argument is the loop's collection or might be an alias of it.

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;
import org.checkerframework.dataflow.qual.SideEffectFree;

class EnhancedForLoopCollectionMutated {

  // :: error: unfulfilled.collection.obligations
  void removeInLoop(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      Resource first = resources.remove(0);
      first.close();
      first.flush();
    }
  }

  // `Collections.reverse` reorders the loop's collection.
  // :: error: unfulfilled.collection.obligations
  void reorderInLoop(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      Collections.reverse(resources);
    }
  }

  static void swapFirstTwo(List<Resource> list) {
    Collections.swap(list, 0, 1);
  }

  // `swapFirstTwo` is a side-effecting method that has the loop's collection as an argument.
  // :: error: unfulfilled.collection.obligations
  void helperMutates(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      swapFirstTwo(resources);
    }
  }

  static void swapFirstTwo(List<Resource> list, Object unused) {
    Collections.swap(list, 0, 1);
  }

  // Only a `@CreatesCollectionObligation` method inserts its null argument.
  // :: error: unfulfilled.collection.obligations
  void helperMutatesWithNullArgument(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      swapFirstTwo(resources, null);
    }
  }

  // `alias` might be the loop's collection, so `swapFirstTwo(alias)` might reorder it.
  // :: error: unfulfilled.collection.obligations
  void aliasMutated(@OwningCollection List<Resource> resources, List<Resource> alias) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      swapFirstTwo(alias);
    }
  }

  // A `List<String>` cannot be the loop's collection, so the side-effecting call `names.add` is
  // allowed.
  void otherCollectionMutated(@OwningCollection List<Resource> resources, List<String> names) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      names.add("element");
    }
  }

  @SuppressWarnings("unchecked")
  static void swapFirstTwoObject(Object list) {
    Collections.swap((List<Resource>) list, 0, 1);
  }

  // An `Object` might be the loop's collection, so `swapFirstTwoObject(alias)` might reorder it.
  // :: error: unfulfilled.collection.obligations
  void objectAliasMutated(@OwningCollection List<Resource> resources, Object alias) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      swapFirstTwoObject(alias);
    }
  }

  static void useResource(Resource r) {}

  // A `Resource` cannot be the loop's collection, so the side-effecting call `useResource(other)`
  // is allowed.
  void resourcePassed(@OwningCollection List<Resource> resources, Resource other) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      useResource(other);
    }
  }

  static class Base {
    void use(List<Resource> list) {}
  }

  static class Derived extends Base {
    @Override
    void use(List<Resource> list) {}
  }

  // `Derived.use` is a side-effecting method that has the loop's collection as an argument.
  // :: error: unfulfilled.collection.obligations
  void overriderMutates(@OwningCollection List<Resource> resources, Derived derived) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      derived.use(resources);
    }
  }

  @SideEffectFree
  static boolean isFirst(List<Resource> list, Resource r) {
    return list.indexOf(r) == 0;
  }

  // Calls to side-effect-free methods that have the loop's collection as a receiver or an argument
  // are allowed.
  void sideEffectFreeCalls(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      if (resources.size() > 1 && !resources.isEmpty() && resources.contains(r)) {
        resources.get(0).toString();
      }
      if (isFirst(resources, r)) {
        r.toString();
      }
      r.close();
      r.flush();
    }
  }

  // A loop over an owning collection field in a `@CollectionFieldDestructor` method follows the
  // same rule.
  @InheritableMustCall("close")
  static class Holder {
    @OwningCollection List<Resource> items = new ArrayList<>();

    @CollectionFieldDestructor("items")
    // :: error: contracts.postcondition
    void close() {
      for (Resource r : items) {
        r.close();
        r.flush();
        Resource first = items.remove(0);
        first.close();
        first.flush();
      }
    }
  }
}
