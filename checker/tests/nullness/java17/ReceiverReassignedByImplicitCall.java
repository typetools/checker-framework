// @below-java17-jdk-skip-test

import java.util.Iterator;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// An argument that contains a switch expression can implicitly invoke methods: close() for a
// try-with-resources statement, and iterator(), hasNext(), and next() for an enhanced for loop.
// If such a method might reassign the receiver expression, then normal completion of the call
// does not show that the receiver expression is non-null afterward.
public class ReceiverReassignedByImplicitCall {

  @Nullable ReceiverReassignedByImplicitCall f;

  @SideEffectFree
  void take(int i) {}

  class ClearingResource implements AutoCloseable {
    @Override
    public void close() {
      f = null;
    }
  }

  class PureResource implements AutoCloseable {
    @Override
    @SideEffectFree
    public void close() {}
  }

  void resourceCloseClearsReceiver(int tag) {
    ClearingResource resource = new ClearingResource();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  void resourceDeclarationCloseClearsReceiver(int tag) {
    // Construct the resource outside the argument, so that only close() might reassign f.
    ClearingResource resource = new ClearingResource();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (ClearingResource alias = resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // A try-with-resources statement does not call close() on a null resource.
  void nullResourceCloseNotCalled(int tag) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (@Nullable ClearingResource alias = null) {}
            yield 0;
          }
        });
    f.toString();
  }

  void resourceCloseIsPure(int tag) {
    PureResource resource = new PureResource();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  class CountingResource implements AutoCloseable {
    int count;

    @Override
    @SideEffectsOnly("this.count")
    public void close() {
      count++;
    }
  }

  // close() modifies only resource.count, which cannot reassign f.
  void resourceCloseSideEffectsOnlyOtherState(int tag) {
    CountingResource resource = new CountingResource();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  void resourceDeclarationCloseSideEffectsOnlyOtherState(int tag) {
    CountingResource resource = new CountingResource();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (CountingResource alias = resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  class CountingBase {
    int count;
  }

  class SuperCountingResource extends CountingBase implements AutoCloseable {
    @Override
    @SideEffectsOnly("super.count")
    public void close() {
      super.count++;
    }
  }

  // close() modifies only resource.count, a field of the superclass, which cannot reassign f.
  void resourceCloseSideEffectsOnlySuperField(int tag) {
    SuperCountingResource resource = new SuperCountingResource();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  class OuterClearingResource implements AutoCloseable {
    @Override
    @SideEffectsOnly("ReceiverReassignedByImplicitCall.this.f")
    public void close() {
      f = null;
    }
  }

  // close() modifies the enclosing instance's f, not resource.f.
  void resourceCloseSideEffectsOnlyEnclosingInstance(int tag) {
    OuterClearingResource resource = new OuterClearingResource();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  static @Nullable ReceiverReassignedByImplicitCall global;

  class GlobalClearingResource implements AutoCloseable {
    @Override
    @SideEffectsOnly("ReceiverReassignedByImplicitCall.global")
    public void close() {
      global = null;
    }
  }

  void resourceCloseSideEffectsOnlyReceiver(int tag) {
    GlobalClearingResource resource = new GlobalClearingResource();
    // :: error: (dereference.of.nullable)
    global.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    global.toString();
  }

  class PureBase {
    @SideEffectFree
    public void close() {}
  }

  // An object of type T is an instance of a subclass of PureBase, so its close() is
  // PureBase.close() or a method that overrides it.
  <T extends PureBase & AutoCloseable> void intersectionClassCloseIsPure(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {
            } catch (Exception e) {
            }
            yield 0;
          }
        });
    f.toString();
  }

  abstract class AbstractCloseBase {
    public abstract void close();
  }

  // AbstractCloseBase.close() is abstract, so the close() that an object of type T has implements
  // both it and PureCloseable.close(), and it is side-effect-free.
  <T extends AbstractCloseBase & PureCloseable> void intersectionAbstractClassCloseIsPure(
      int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  abstract class PureAbstractCloseBase implements PureCloseable {
    @Override
    @SideEffectFree
    public abstract void close();
  }

  // PureAbstractCloseBase.close() overrides PureCloseable.close(), and it is side-effect-free.
  <T extends PureAbstractCloseBase & PureCloseable>
      void intersectionOverridingAbstractClassCloseIsPure(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  // AbstractCloseBase.close() is abstract, and UncheckedCloseable.close() might reassign f.
  <T extends AbstractCloseBase & UncheckedCloseable>
      void intersectionAbstractClassCloseMightClearReceiver(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  abstract class SideEffectFreeAbstractCloseBase {
    @SideEffectFree
    public abstract void close();
  }

  // SideEffectFreeAbstractCloseBase.close() is abstract, so the close() that an object of type T
  // has implements both it and UncheckedCloseable.close(), and it is side-effect-free.
  <T extends SideEffectFreeAbstractCloseBase & UncheckedCloseable>
      void intersectionPureAbstractClassCloseIsPure(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  abstract class GlobalClearingAbstractCloseBase {
    @SideEffectsOnly("ReceiverReassignedByImplicitCall.global")
    public abstract void close();
  }

  interface TickingCloseable extends AutoCloseable {
    @Override
    @SideEffectsOnly("ReceiverReassignedByImplicitCall.ticks")
    void close();
  }

  // The contracts of the two close() methods are equally restrictive, so both are used, and
  // GlobalClearingAbstractCloseBase.close() might reassign global.
  <T extends GlobalClearingAbstractCloseBase & TickingCloseable>
      void intersectionEquallyRestrictiveContractsAreBothUsed(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    global.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    global.toString();
  }

  // Does not extend AutoCloseable.
  interface PureClose {
    @SideEffectFree
    void close();
  }

  // Neither interface extends the other.  The close() that an object of type T has implements both
  // methods, so it is side-effect-free.
  <T extends AutoCloseable & PureClose> void intersectionUnrelatedInterfaceCloseIsPure(
      int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {
            } catch (Exception e) {
            }
            yield 0;
          }
        });
    f.toString();
  }

  // As above, but the side-effect-free method is in the first component.
  <T extends PureClose & AutoCloseable> void intersectionUnrelatedInterfaceCloseIsPureReversed(
      int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {
            } catch (Exception e) {
            }
            yield 0;
          }
        });
    f.toString();
  }

  interface ImpureClose {
    void close();
  }

  // Neither close() method is side-effect-free.
  <T extends AutoCloseable & ImpureClose>
      void intersectionUnrelatedInterfaceCloseMightClearReceiver(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {
            } catch (Exception e) {
            }
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  interface GlobalClearingClose {
    @SideEffectsOnly("ReceiverReassignedByImplicitCall.global")
    void close();
  }

  // The contracts of the two unrelated interface methods are equally restrictive, so both are
  // used, and GlobalClearingClose.close() might reassign global.
  <T extends TickingCloseable & GlobalClearingClose>
      void intersectionEquallyRestrictiveInterfaceContractsAreBothUsed(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    global.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    global.toString();
  }

  interface Marker {
    // A static method is not the close() that a try-with-resources statement invokes.  This one
    // is not side-effect-free.
    static void close() {}
  }

  // The resource's close() is AutoCloseable.close(), which might reassign f.
  <T extends Marker & AutoCloseable> void staticCloseIsIgnored(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {
            } catch (Exception e) {
            }
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // The resource's close() is PureCloseable.close(), not the static Marker.close(), which is not
  // side-effect-free.
  <T extends Marker & PureCloseable> void intersectionCloseIsPure(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  class ResourceBase {
    // Not inherited by PureResourceWithPrivateClose, so try-with-resources does not invoke it.
    private void close() {
      f = null;
    }
  }

  class PureResourceWithPrivateClose extends ResourceBase implements AutoCloseable {
    @Override
    @SideEffectFree
    public void close() {}
  }

  void resourceCloseIsPureDespitePrivateSuperclassClose(int tag) {
    PureResourceWithPrivateClose resource = new PureResourceWithPrivateClose();
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  class ResourceBaseWithoutClose {}

  interface PureCloseable extends AutoCloseable {
    @Override
    @SideEffectFree
    void close();
  }

  interface UncheckedCloseable extends AutoCloseable {
    @Override
    void close();
  }

  // The erasure of T is ResourceBaseWithoutClose, which has no close() method.  The close() that
  // try-with-resources invokes is PureCloseable.close().
  <T extends ResourceBaseWithoutClose & PureCloseable> void intersectionResourceCloseIsPure(
      int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  // The private ResourceBase.close() is not a member of the intersection type, so
  // try-with-resources
  // invokes PureCloseable.close().
  <T extends ResourceBase & PureCloseable> void intersectionResourceCloseIsPureDespitePrivateClose(
      int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  // PureCloseable.close() overrides AutoCloseable.close(), so try-with-resources invokes
  // PureCloseable.close().
  <T extends AutoCloseable & PureCloseable> void intersectionResourceOverridingCloseIsPure(
      int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    f.toString();
  }

  <T extends ResourceBaseWithoutClose & UncheckedCloseable>
      void intersectionResourceCloseMightClearReceiver(int tag, T resource) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try (resource) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  class SefToString {
    @Override
    @SideEffectFree
    public String toString() {
      return "";
    }
  }

  // A failing assert statement converts its detail message to a string.  A String detail and a
  // detail with a side-effect-free toString() do not reassign f.
  void assertDetailIsPure(int tag, SefToString detail) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            assert tag > 0 : "message";
            assert tag > 1 : detail;
            yield 0;
          }
        });
    f.toString();
  }

  static int ticks;

  // Object.toString() is side-effect-free, and purity annotations are inherited.  So the Checker
  // Framework reports each field assignment in an overriding toString() method, and it treats the
  // method as side-effect-free elsewhere, even if the method is annotated with @SideEffectsOnly.

  class TickingToString {
    @Override
    @SuppressWarnings("purity.annotation.conflict") // @SideEffectFree is inherited, not written
    @SideEffectsOnly("ReceiverReassignedByImplicitCall.ticks")
    public String toString() {
      // :: error: (purity.assign.field)
      ticks++;
      return "";
    }
  }

  class CountingToString {
    int count;

    @Override
    @SuppressWarnings("purity.annotation.conflict") // @SideEffectFree is inherited, not written
    @SideEffectsOnly("this.count")
    public String toString() {
      // :: error: (purity.assign.field)
      count++;
      return "";
    }
  }

  class ClearingToString {
    @Override
    public String toString() {
      // :: error: (purity.assign.field)
      f = null;
      return "";
    }
  }

  // String concatenation implicitly invokes toString(), which is treated as side-effect-free.
  void stringConversionSideEffectsOnlyOtherState(
      int tag, TickingToString ticking, CountingToString counting) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            String unused = "" + ticking + counting;
            yield 0;
          }
        });
    f.toString();
  }

  // The Checker Framework reports the assignment to f in ClearingToString.toString(), not here.
  void stringConversionClearsReceiver(int tag, ClearingToString clearing) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            String unused = "" + clearing;
            yield 0;
          }
        });
    f.toString();
  }

  // A try statement without resources invokes no method.
  void tryWithoutResources(int tag) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            try {
            } finally {
            }
            yield 0;
          }
        });
    f.toString();
  }

  // The iterator() method of an arbitrary Iterable might reassign f.
  void iterableMightClearReceiver(int tag, Iterable<Object> iterable) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : iterable) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  class ClearingIterable implements Iterable<Object> {
    @Override
    public Iterator<Object> iterator() {
      f = null;
      return new java.util.ArrayList<Object>().iterator();
    }
  }

  void iteratorClearsReceiver(int tag, ClearingIterable iterable) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : iterable) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // Iterator.hasNext() is side-effect-free, and purity annotations are inherited.  So the Checker
  // Framework reports the field assignment in hasNext() and treats BaseIterator.hasNext() as
  // side-effect-free elsewhere.  Iterator.next() is not side-effect-free.
  abstract class BaseIterator implements Iterator<Object> {
    @Override
    public boolean hasNext() {
      // :: error: (purity.assign.field)
      f = null;
      return false;
    }

    @Override
    public Object next() {
      f = null;
      return "";
    }
  }

  abstract class PureIterator extends BaseIterator {
    @Override
    @SideEffectFree
    public boolean hasNext() {
      return false;
    }

    @Override
    @SideEffectFree
    public Object next() {
      return "";
    }
  }

  abstract class PureItems implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract PureIterator iterator();
  }

  abstract class ClearingItems implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract BaseIterator iterator();
  }

  void iteratorIsPure(int tag, PureItems items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  abstract class CountingItems implements Iterable<Object> {
    int count;

    @Override
    @SideEffectsOnly("this.count")
    public abstract PureIterator iterator();
  }

  // iterator() modifies only items.count, which cannot reassign f.
  void iteratorSideEffectsOnlyOtherState(int tag, CountingItems items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  abstract class GenericItems<I extends BaseIterator> implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  // The loop uses a PureIterator, though iterator() is declared to return I, whose bound is
  // BaseIterator.
  void genericIteratorIsPure(int tag, GenericItems<PureIterator> items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  // The upper bound of T is GenericItems<PureIterator>, so the loop uses a PureIterator.
  <T extends GenericItems<PureIterator>> void typeVariableIteratorIsPure(int tag, T items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  <T extends GenericItems<BaseIterator>> void typeVariableIteratorClearsReceiver(int tag, T items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  void genericIteratorClearsReceiver(int tag, GenericItems<BaseIterator> items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // BaseIterator.next() might reassign f.
  void nextClearsReceiver(int tag, ClearingItems items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // The iterable's type is a type variable whose bound is an intersection type.
  <T extends GenericItems<PureIterator> & Marker> void intersectionIteratorIsPure(
      int tag, T items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  interface PureBroadItems extends Iterable<Object> {
    @Override
    @SideEffectFree
    Iterator<Object> iterator();
  }

  interface PureIteratorSource {
    PureIterator iterator();
  }

  interface BaseIteratorSource {
    BaseIterator iterator();
  }

  // PureBroadItems.iterator() has the more restrictive side-effect contract, and
  // PureIteratorSource.iterator() has the more specific return type.  The method that runs
  // implements both, so it is side-effect-free and returns a PureIterator.
  <T extends PureBroadItems & PureIteratorSource> void intersectionCovariantIteratorIsPure(
      int tag, T items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  <T extends PureIteratorSource & PureBroadItems> void intersectionCovariantIteratorIsPureReversed(
      int tag, T items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  // The most specific return type is BaseIterator, and BaseIterator.next() might reassign f.
  <T extends PureBroadItems & BaseIteratorSource> void intersectionCovariantIteratorClearsReceiver(
      int tag, T items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  abstract class PureItemsOf<I extends PureIterator> implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract I iterator();
  }

  // The bound of T has a wildcard type argument whose bound is BaseIterator.  The capture of
  // the bound gives iterator() a return type whose upper bound is glb(BaseIterator,
  // PureIterator), which is PureIterator, so the loop uses a PureIterator.
  <T extends PureItemsOf<? extends BaseIterator>> void wildcardBoundIteratorIsPure(
      int tag, T items) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : items) {}
            yield 0;
          }
        });
    f.toString();
  }

  interface PureItemsInterface extends Iterable<Object> {
    @Override
    @SideEffectFree
    PureIterator iterator();
  }

  @SuppressWarnings("serial")
  abstract static class PureItemsException1 extends Exception implements PureItemsInterface {}

  @SuppressWarnings("serial")
  abstract static class PureItemsException2 extends Exception implements PureItemsInterface {}

  void throwsPureItems() throws PureItemsException1, PureItemsException2 {}

  // The iterable is a multi-catch parameter, whose type is a union type.  Its members are those of
  // the least upper bound of the alternatives, Exception & PureItemsInterface, so the loop uses a
  // PureIterator.
  void multiCatchIteratorIsPure(int tag) {
    try {
      throwsPureItems();
    } catch (PureItemsException1 | PureItemsException2 items) {
      // :: error: (dereference.of.nullable)
      f.take(
          switch (tag) {
            default -> {
              for (Object ignored : items) {}
              yield 0;
            }
          });
      f.toString();
    }
  }

  void arrayLoop(int tag, Object[] array) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            for (Object ignored : array) {}
            yield 0;
          }
        });
    f.toString();
  }
}
