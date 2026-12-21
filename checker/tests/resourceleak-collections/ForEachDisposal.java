// A call to `forEach` whose action calls the must-call methods on its parameter disposes of the
// collection's elements, like an enhanced `for` loop.

import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;
import org.checkerframework.dataflow.qual.SideEffectFree;

class ForEachDisposal {
  void blockLambda() {
    ArrayList<Resource> resources = new ArrayList<>();
    resources.add(new Resource());
    resources.forEach(r -> {
      r.close();
      r.flush();
    });
    checkArgIsOCWO(resources);
  }

  void parenthesizedLambda(@OwningCollection List<Resource> resources) {
    resources.forEach(
        (r -> {
          r.close();
          r.flush();
        }));
    checkArgIsOCWO(resources);
  }

  // :: error: unfulfilled.collection.obligations
  void partial(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> r.close());
    // :: error: argument
    checkArgIsOCWO(resources);
  }

  void twoPartialCalls(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> r.close());
    resources.forEach(r -> r.flush());
    // Each call only disposes of one method, so the CO type is not refined.
    // :: error: argument
    checkArgIsOCWO(resources);
  }

  void returnAfterDisposal(@OwningCollection List<Resource> resources, boolean b) {
    resources.forEach(r -> {
      r.close();
      r.flush();
      if (b) {
        return;
      }
    });
    checkArgIsOCWO(resources);
  }

  // :: error: unfulfilled.collection.obligations
  void returnBeforeDisposal(@OwningCollection List<Resource> resources, boolean b) {
    resources.forEach(r -> {
      if (b) {
        return;
      }
      r.close();
      r.flush();
    });
  }

  void helper(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> closeAndFlush(r));
    checkArgIsOCWO(resources);
  }

  @EnsuresCalledMethods(
      value = "#1",
      methods = {"close", "flush"})
  void closeAndFlush(Resource r) {
    r.close();
    r.flush();
  }

  void tryCatch(@OwningCollection List<FileInputStream> streams) {
    streams.forEach(stream -> {
      try {
        stream.close();
      } catch (IOException e) {
      }
    });
    checkStreamsAreOCWO(streams);
  }

  void nullCheck(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> {
      if (r != null) {
        r.close();
        r.flush();
      }
    });
    checkArgIsOCWO(resources);
  }

  @InheritableMustCall("close")
  static class CloseOnlyResource {
    void close() {}

    void inspect() {}
  }

  void expressionLambda(@OwningCollection List<CloseOnlyResource> resources) {
    resources.forEach(r -> r.close());
    checkCloseOnlyIsOCWO(resources);
  }

  void methodReference(@OwningCollection List<CloseOnlyResource> resources) {
    resources.forEach(CloseOnlyResource::close);
    checkCloseOnlyIsOCWO(resources);
  }

  // :: error: unfulfilled.collection.obligations
  void unrelatedMethodReference(@OwningCollection List<CloseOnlyResource> resources) {
    resources.forEach(CloseOnlyResource::inspect);
    // :: error: argument
    checkCloseOnlyIsOCWO(resources);
  }

  void callResult() {
    getResources()
        .forEach(r -> {
          r.close();
          r.flush();
        });
  }

  void callResultPartial() {
    // :: error: unfulfilled.collection.obligations
    getResources().forEach(r -> r.close());
  }

  @OwningCollection
  List<Resource> getResources() {
    List<Resource> resources = new ArrayList<>();
    resources.add(new Resource());
    return resources;
  }

  void notOwning(List<Resource> resources) {
    resources.forEach(r -> {
      r.close();
      r.flush();
    });
    // :: error: argument
    checkArgIsOCWO(resources);
  }

  @InheritableMustCall("close")
  static class Owner {
    @OwningCollection List<Resource> resources = new ArrayList<>();

    @CollectionFieldDestructor("resources")
    void close() {
      resources.forEach(r -> {
        r.close();
        r.flush();
      });
    }
  }

  void insideLambda() {
    Runnable action =
        () -> {
          List<Resource> resources = new ArrayList<>();
          resources.add(new Resource());
          resources.forEach(r -> {
            r.close();
            r.flush();
          });
          checkArgIsOCWO(resources);
        };
  }

  {
    List<Resource> resources = new ArrayList<>();
    resources.add(new Resource());
    resources.forEach(r -> {
      r.close();
      r.flush();
    });
    checkArgIsOCWO(resources);
  }

  // Known false positive: calls through an alias of the parameter are not recognized.
  // :: error: unfulfilled.collection.obligations
  void alias(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> {
      Resource s = r;
      s.close();
      s.flush();
    });
  }

  // :: error: unfulfilled.collection.obligations
  void exceptionalReturn(@OwningCollection List<Resource> resources, boolean b) {
    try {
      resources.forEach(r -> {
        r.close();
        r.flush();
        if (b) {
          throw new IllegalStateException();
        }
      });
    } catch (IllegalStateException e) {
      // :: error: argument
      checkArgIsOCWO(resources);
    }
  }

  // :: error: unfulfilled.collection.obligations
  void consumerVariable(@OwningCollection List<Resource> resources) {
    Consumer<Resource> action = r -> closeAndFlush(r);
    resources.forEach(action);
  }

  // :: error: unfulfilled.collection.obligations
  void boundReference(@OwningCollection List<Resource> resources) {
    resources.forEach(this::closeAndFlush);
  }

  void nestedLambda(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> {
      Runnable action = () -> {};
      r.close();
      r.flush();
    });
    checkArgIsOCWO(resources);
  }

  // :: error: unfulfilled.collection.obligations
  void nestedCallsDoNotCount(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> {
      Runnable action = () -> closeAndFlush(r);
    });
  }

  // `swapFirstTwo` is a side-effecting method that has the collection as an argument.
  // :: error: unfulfilled.collection.obligations
  void helperMutates(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> {
      r.close();
      r.flush();
      swapFirstTwo(resources);
    });
  }

  // A call to a side-effect-free method that has the collection as an argument is allowed.
  void sideEffectFreeCall(@OwningCollection List<Resource> resources) {
    resources.forEach(r -> {
      if (isFirst(resources, r)) {
        r.toString();
      }
      r.close();
      r.flush();
    });
    checkArgIsOCWO(resources);
  }

  static void swapFirstTwo(List<Resource> list) {
    Collections.swap(list, 0, 1);
  }

  @SideEffectFree
  static boolean isFirst(List<Resource> list, Resource r) {
    return list.indexOf(r) == 0;
  }

  void checkArgIsOCWO(@OwningCollectionWithoutObligation Iterable<Resource> resources) {}

  void checkCloseOnlyIsOCWO(
      @OwningCollectionWithoutObligation Iterable<CloseOnlyResource> resources) {}

  void checkStreamsAreOCWO(@OwningCollectionWithoutObligation Iterable<FileInputStream> streams) {}
}
