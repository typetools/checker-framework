package org.checkerframework.framework.type;

import com.google.common.collect.Ordering;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.lang.annotation.Annotation;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.afu.scenelib.el.AField;
import org.checkerframework.afu.scenelib.el.AMethod;
import org.checkerframework.checker.formatter.qual.FormatMethod;
import org.checkerframework.checker.initialization.qual.UnderInitialization;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceImplementation;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceJavaParserStorage;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceJavaParserStorage.InferredDeclared;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceScenesStorage;
import org.checkerframework.dataflow.analysis.Analysis;
import org.checkerframework.dataflow.analysis.Analysis.BeforeOrAfter;
import org.checkerframework.dataflow.analysis.AnalysisResult;
import org.checkerframework.dataflow.analysis.ReturnStatementStore;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.UnderlyingAST;
import org.checkerframework.dataflow.cfg.UnderlyingAST.CFGLambda;
import org.checkerframework.dataflow.cfg.UnderlyingAST.CFGMethod;
import org.checkerframework.dataflow.cfg.UnderlyingAST.CFGStatement;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizer;
import org.checkerframework.dataflow.cfg.visualize.DOTCFGVisualizer;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAbstractAnalysis.FieldInitialValue;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractTransfer;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFCFGBuilder;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.qual.DefaultFor;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.DefaultQualifierInHierarchy;
import org.checkerframework.framework.qual.EnsuresQualifier;
import org.checkerframework.framework.qual.EnsuresQualifierIf;
import org.checkerframework.framework.qual.MonotonicQualifier;
import org.checkerframework.framework.qual.QualifierForLiterals;
import org.checkerframework.framework.qual.RelevantJavaTypes;
import org.checkerframework.framework.qual.RequiresQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedUnionType;
import org.checkerframework.framework.type.poly.DefaultQualifierPolymorphism;
import org.checkerframework.framework.type.poly.QualifierPolymorphism;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.LiteralTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.PropagationTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.type.typeannotator.DefaultForTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.DefaultQualifierForUseTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.IrrelevantTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.PropagationTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.framework.util.Contract;
import org.checkerframework.framework.util.ContractsFromMethod;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.framework.util.defaults.QualifierDefaults;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.framework.util.dependenttypes.DependentTypesTreeAnnotator;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.PatternCaseLabelUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;
import org.checkerframework.javacutil.UserError;
import org.plumelib.reflection.Signatures;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.MapsP;
import org.plumelib.util.SystemP;

/**
 * A factory that extends {@link AnnotatedTypeFactory} to optionally use flow-sensitive qualifier
 * inference.
 *
 * <p>It also adds other features: qualifier polymorphism, default annotations via {@link
 * DefaultFor}, user-specified defaults via {@link DefaultQualifier}, standardization via {@link
 * DependentTypesHelper}, etc. Those features, and {@link #addComputedTypeAnnotations} (other than
 * the part related to flow-sensitivity), could and should be in the superclass {@link
 * AnnotatedTypeFactory}; it is not clear why they are defined in this class.
 */
public abstract class GenericAnnotatedTypeFactory<
        Value extends CFAbstractValue<Value>,
        Store extends CFAbstractStore<Value, Store>,
        TransferFunction extends CFAbstractTransfer<Value, Store, TransferFunction>,
        FlowAnalysis extends CFAbstractAnalysis<Value, Store, TransferFunction>>
    extends AnnotatedTypeFactory {

  /**
   * If true, output verbose, low-level debugging messages. Also see {@code TreeAnnotator.debug} and
   * {@link AnnotatedTypeFactory#debugGat}.
   */
  private static final boolean debug = false;

  /** To cache the supported monotonic type qualifiers. */
  private @MonotonicNonNull Set<Class<? extends Annotation>> supportedMonotonicQuals;

  /**
   * Used to annotate types based on the given un-annotated types. The type might be for source code
   * or bytecode.
   */
  protected TypeAnnotator typeAnnotator;

  /** For use in addAnnotationsFromDefaultForType. */
  private DefaultQualifierForUseTypeAnnotator defaultQualifierForUseTypeAnnotator;

  /** For use in addAnnotationsFromDefaultForType. */
  private DefaultForTypeAnnotator defaultForTypeAnnotator;

  /** Used to annotate types based on a given tree. */
  protected TreeAnnotator treeAnnotator;

  /** To handle any polymorphic types. */
  protected QualifierPolymorphism poly;

  /** To handle defaults specified by the user. */
  protected QualifierDefaults defaults;

  /** To handle dependent type annotations and contract expressions. */
  protected DependentTypesHelper dependentTypesHelper;

  /** To handle method pre- and postconditions. */
  protected final ContractsFromMethod contractsUtils;

  /**
   * The Java types on which users can write this type system's type annotations. null means no
   * restrictions. Arrays are handled by the separate field {@link #arrayTypesAreRelevant}.
   *
   * <p>If the relevant type is generic, this contains its erasure.
   *
   * <p>Although a {@code Class<?>} object exists for every element, this does not contain those
   * {@code Class<?>} objects because the elements will be compared to TypeMirrors for which Class
   * objects might not exist (they might not be on the classpath).
   */
  public final @Nullable Set<TypeMirror> relevantJavaTypes;

  /** True if users can write type annotations from this type system on arrays. */
  protected final boolean arrayTypesAreRelevant;

  // Flow related fields

  /** True if flow should be used by default. */
  protected static boolean flowByDefault = true;

  /**
   * True if flow-sensitive type refinement analysis should be used. This value can be changed when
   * an AnnotatedTypeMirror without annotations from data flow is required.
   *
   * @see #getAnnotatedTypeLhs(Tree)
   */
  private boolean useFlow;

  /** True if this type factory is configured to use flow-sensitive type refinement. */
  private final boolean everUseFlow;

  /**
   * True if the local variable default annotation should be applied to type variables.
   *
   * <p>It is initialized to true if data flow is used by the checker. It is set to false when
   * getting the assignment context for type argument inference.
   *
   * @see GenericAnnotatedTypeFactory#getAnnotatedTypeLhsNoTypeVarDefault
   */
  private boolean shouldDefaultTypeVarLocals;

  /**
   * Elements representing variables for which the type of the initializer is being determined in
   * order to apply qualifier parameter defaults.
   *
   * <p>Local variables with a qualifier parameter get their declared type from the type of their
   * initializer. Sometimes the initializer's type depends on the type of the variable, such as
   * during type variable inference or when a variable is used in its own initializer as in "Object
   * o = (o = null)". This creates a circular dependency resulting in infinite recursion. To prevent
   * this, variables in this set should not be typed based on their initializer, but by using normal
   * defaults.
   *
   * <p>This set should only be modified in
   * GenericAnnotatedTypeFactory#applyLocalVariableQualifierParameterDefaults which clears variables
   * after computing their initializer types.
   *
   * @see GenericAnnotatedTypeFactory#applyLocalVariableQualifierParameterDefaults
   */
  private final Set<VariableElement> variablesUnderInitialization = new HashSet<>();

  /**
   * Caches types of initializers for local variables with a qualifier parameter, so that they
   * aren't computed each time the type of a variable is looked up.
   *
   * @see GenericAnnotatedTypeFactory#applyLocalVariableQualifierParameterDefaults
   */
  private final Map<Tree, AnnotatedTypeMirror> initializerCache;

  /**
   * True if the analysis should assume that side effects to a value can change the type of aliased
   * references.
   *
   * <p>For many type systems, once a local variable's type is refined, side effects to the
   * variable's value do not change the variable's type annotations. For some type systems, a side
   * effect to the value could change them; set this field to true.
   */
  // Not final so that subclasses can set it.
  public boolean sideEffectsUnrefineAliases = false;

  /**
   * True if this checker either has one or more subcheckers, or if this checker is a subchecker.
   * False otherwise. All uses of the methods {@link #addSharedCFGForTree(Tree, ControlFlowGraph)}
   * and {@link #getSharedCFGForTree(Tree)} should be guarded by a check that this is true.
   */
  public final boolean hasOrIsSubchecker;

  /** An empty store. */
  // Set in postInit only
  protected Store emptyStore;

  /**
   * {@code analysis.getResult()} is the result of the most recent analysis. Compare to {@link
   * #flowResult}.
   */
  // Set in postInit only
  protected FlowAnalysis analysis;

  // Set in postInit only
  protected TransferFunction transfer;

  // Maintain for every class the store that is used when we analyze initialization code
  protected Store initializationStore;

  // Maintain for every class the store that is used when we analyze static initialization code
  protected Store initializationStaticStore;

  /**
   * Caches for {@link AnalysisResult#runAnalysisFor(Node, Analysis.BeforeOrAfter, TransferInput,
   * IdentityHashMap, Map)}. This cache is enabled if {@link #shouldCache} is true. The cache size
   * is derived from {@link #getCacheSize()}.
   *
   * @see AnalysisResult#runAnalysisFor(Node, Analysis.BeforeOrAfter, TransferInput,
   *     IdentityHashMap, Map)
   */
  // This is only used in `getStoreBefore()` and `getStoreAfter()`.
  // We do not understand its relationship to the `analysisCaches` field of each result.
  protected final Map<
          TransferInput<Value, Store>, IdentityHashMap<Node, TransferResult<Value, Store>>>
      flowResultAnalysisCaches;

  /**
   * Subcheckers share the same ControlFlowGraph for each analyzed code statement. This maps from
   * code statements to the shared control flow graphs. This map is null in all subcheckers (i.e.,
   * any checker for which getParentChecker() returns non-null). This map is also unused (and
   * therefore null) for a checker with no subcheckers with which it can share CFGs.
   *
   * <p>The initial capacity of the map is set by {@link #getCacheSize()}.
   */
  protected @MonotonicNonNull Map<Tree, ControlFlowGraph> subcheckerSharedCFG;

  /**
   * If true, {@link #setRoot(CompilationUnitTree)} should clear the {@link #subcheckerSharedCFG}
   * map, freeing memory.
   *
   * <p>For each compilation unit, all the subcheckers run first and finally the ultimate parent
   * checker runs. The ultimate parent checker's {@link #setRoot(CompilationUnitTree)} (the last to
   * run) sets this field to true.
   *
   * <p>In the first subchecker to run for the next compilation unit, {@link
   * #setRoot(CompilationUnitTree)} observes the true value, clears the {@link #subcheckerSharedCFG}
   * map, and sets this field back to false. That first subchecker will create a CFG and re-populate
   * the map, and subsequent subcheckers will use the map.
   */
  protected boolean shouldClearSubcheckerSharedCFGs = true;

  /**
   * Creates a type factory. Its compilation unit is not yet set.
   *
   * @param checker the checker to which this type factory belongs
   * @param useFlow true if flow analysis should be performed
   */
  @SuppressWarnings("this-escape")
  protected GenericAnnotatedTypeFactory(BaseTypeChecker checker, boolean useFlow) {
    super(checker);

    this.everUseFlow = useFlow;
    this.shouldDefaultTypeVarLocals = useFlow;
    this.useFlow = useFlow;

    this.flowResult = null;
    this.regularExitStores = new IdentityHashMap<>();
    this.exceptionalExitStores = new IdentityHashMap<>();
    this.methodInvocationStores = new IdentityHashMap<>();
    this.returnStatementStores = new IdentityHashMap<>();

    this.initializationStore = null;
    this.initializationStaticStore = null;

    this.cfgVisualizer = createCFGVisualizer();
    this.handleCFGViz = checker.hasOption("flowdotdir") || checker.hasOption("cfgviz");

    if (shouldCache) {
      int cacheSize = getCacheSize();
      flowResultAnalysisCaches = MapsP.createLruCache(cacheSize);
      initializerCache = MapsP.createLruCache(cacheSize);
    } else {
      flowResultAnalysisCaches = null;
      initializerCache = null;
    }

    RelevantJavaTypes relevantJavaTypesAnno =
        checker.getClass().getAnnotation(RelevantJavaTypes.class);
    if (relevantJavaTypesAnno == null) {
      this.relevantJavaTypes = null;
      this.arrayTypesAreRelevant = true;
    } else {
      Types types = getChecker().getTypeUtils();
      Elements elements = getElementUtils();
      Class<?>[] classes = relevantJavaTypesAnno.value();
      Set<TypeMirror> relevantJavaTypesTemp = new HashSet<>(MapsP.mapCapacity(classes.length));
      boolean arrayTypesAreRelevantTemp = false;
      for (Class<?> clazz : classes) {
        if (clazz == Object[].class) {
          arrayTypesAreRelevantTemp = true;
        } else if (clazz.isArray()) {
          throw new TypeSystemError(
              "Don't use arrays other than Object[] in @RelevantJavaTypes on "
                  + this.getClass().getSimpleName());
        } else {
          TypeMirror relevantType = TypesUtils.typeFromClass(clazz, types, elements);
          TypeMirror erased = types.erasure(relevantType);
          relevantJavaTypesTemp.add(erased);
        }
      }
      this.relevantJavaTypes = Collections.unmodifiableSet(relevantJavaTypesTemp);
      this.arrayTypesAreRelevant = arrayTypesAreRelevantTemp;
    }

    contractsUtils = createContractsFromMethod();

    hasOrIsSubchecker =
        !this.getChecker().getSubcheckers().isEmpty()
            || this.getChecker().getParentChecker() != null;

    // Every subclass must call postInit, but it must be called after
    // all other initialization is finished.
  }

  @Override
  protected void postInit(
      @UnderInitialization(GenericAnnotatedTypeFactory.class) GenericAnnotatedTypeFactory<Value, Store, TransferFunction, FlowAnalysis> this) {
    super.postInit();

    this.dependentTypesHelper = createDependentTypesHelper();
    this.defaults = createAndInitQualifierDefaults();
    this.treeAnnotator = createTreeAnnotator();
    this.typeAnnotator = createTypeAnnotator();
    this.defaultQualifierForUseTypeAnnotator = createDefaultForUseTypeAnnotator();
    this.defaultForTypeAnnotator = createDefaultForTypeAnnotator();

    this.poly = createQualifierPolymorphism();

    this.analysis = createFlowAnalysis();
    this.transfer = analysis.getTransferFunction();
    this.emptyStore = analysis.createEmptyStore(transfer.usesSequentialSemantics());

    this.parseAnnotationFiles();
  }

  /**
   * Performs flow-sensitive type refinement on {@code classTree} if this type factory is configured
   * to do so.
   *
   * @param classTree tree on which to perform flow-sensitive type refinement
   */
  @Override
  public void preProcessClassTree(ClassTree classTree) {
    if (this.everUseFlow) {
      performFlowAnalysisForClassOnce(classTree);
    }
  }

  /**
   * Creates a type factory. Its compilation unit is not yet set.
   *
   * @param checker the checker to which this type factory belongs
   */
  protected GenericAnnotatedTypeFactory(BaseTypeChecker checker) {
    this(checker, flowByDefault);
  }

  @Override
  public void setRoot(@Nullable CompilationUnitTree root) {
    if (this.defaultQualifierForUseTypeAnnotator == null) {
      throw new TypeSystemError(
          "Does the constructor for %s call postInit()?", this.getClass().getSimpleName());
    }

    // The defaults of an element can depend on the @DefaultQualifier annotations in the ajava file
    // for the current compilation unit, which super.setRoot replaces.  Clear the cache before
    // super.setRoot, which parses the new ajava file and may compute types (such as for fake
    // overrides) that must not use the previous compilation unit's defaults.  Clear it again
    // afterward, because defaults computed during parsing do not reflect the new ajava file.
    boolean ajava = checker.hasOption("ajava");
    if (ajava) {
      this.defaults.clearDefaultsAtCache();
    }
    super.setRoot(root);
    if (ajava) {
      this.defaults.clearDefaultsAtCache();
    }
    this.scannedClasses.clear();
    this.reachableNodes.clear();
    this.flowResult = null;
    this.regularExitStores.clear();
    this.exceptionalExitStores.clear();
    this.methodInvocationStores.clear();
    this.returnStatementStores.clear();
    this.initializationStore = null;
    this.initializationStaticStore = null;

    if (shouldCache) {
      this.flowResultAnalysisCaches.clear();
      this.initializerCache.clear();
      this.defaultQualifierForUseTypeAnnotator.clearCache();

      if (this.checker.getParentChecker() == null) {
        // This is an ultimate parent checker, so after it runs the shared CFG it is using
        // will no longer be needed, and can be cleared.
        this.shouldClearSubcheckerSharedCFGs = true;
        if (this.checker.getSubcheckers().isEmpty()) {
          // If this checker has no subcheckers, then any maps that are currently
          // being maintained should be cleared right away.
          clearSharedCFG(this);
        }
      } else {
        GenericAnnotatedTypeFactory<?, ?, ?, ?> ultimateParentATF =
            this.checker.getUltimateParentChecker().getTypeFactory();
        clearSharedCFG(ultimateParentATF);
      }
    }
  }

  /**
   * Clears the caches associated with the shared CFG for the given type factory, if it is safe to
   * do so.
   *
   * @param factory a type factory
   */
  private void clearSharedCFG(GenericAnnotatedTypeFactory<?, ?, ?, ?> factory) {
    if (factory.shouldClearSubcheckerSharedCFGs) {
      // This is the first subchecker running in a group that share CFGs, so it must clear its
      // ultimate parent's shared CFG before adding a new shared CFG.
      factory.shouldClearSubcheckerSharedCFGs = false;
      if (factory.subcheckerSharedCFG != null) {
        factory.subcheckerSharedCFG.clear();
      }
      // The same applies to this map.
      factory.artificialTreeToEnclosingElementMap.clear();
    }
  }

  // **********************************************************************
  // Factory Methods for the appropriate annotator classes
  // **********************************************************************

  /**
   * Returns an immutable set of the <em>monotonic</em> type qualifiers supported by this checker.
   *
   * @return the monotonic type qualifiers supported by this processor, or an empty set if none
   * @see MonotonicQualifier
   */
  public final Set<Class<? extends Annotation>> getSupportedMonotonicTypeQualifiers() {
    if (supportedMonotonicQuals == null) {
      supportedMonotonicQuals = new HashSet<>();
      for (Class<? extends Annotation> anno : getSupportedTypeQualifiers()) {
        MonotonicQualifier mono = anno.getAnnotation(MonotonicQualifier.class);
        if (mono != null) {
          supportedMonotonicQuals.add(anno);
        }
      }
    }
    return supportedMonotonicQuals;
  }

  /**
   * Returns a {@link TreeAnnotator} that adds annotations to a type based on the contents of a
   * tree.
   *
   * <p>The default tree annotator is a {@link ListTreeAnnotator} of the following:
   *
   * <ol>
   *   <li>{@link PropagationTreeAnnotator}: Propagates annotations from subtrees
   *   <li>{@link LiteralTreeAnnotator}: Adds annotations based on {@link QualifierForLiterals}
   *       meta-annotations
   *   <li>{@link DependentTypesTreeAnnotator}: Adapts dependent annotations based on context
   * </ol>
   *
   * <p>Subclasses can override this method to specify additional tree annotators, for example:
   *
   * <pre>
   * new ListTreeAnnotator(super.createTreeAnnotator(), new KeyLookupTreeAnnotator(this));
   * </pre>
   *
   * @return a tree annotator
   */
  protected TreeAnnotator createTreeAnnotator() {
    List<TreeAnnotator> treeAnnotators = new ArrayList<>(2);
    treeAnnotators.add(new PropagationTreeAnnotator(this));
    treeAnnotators.add(new LiteralTreeAnnotator(this).addStandardLiteralQualifiers());
    if (dependentTypesHelper.hasDependentAnnotations()) {
      treeAnnotators.add(dependentTypesHelper.createDependentTypesTreeAnnotator());
    }
    return new ListTreeAnnotator(treeAnnotators);
  }

  /**
   * Returns a {@link TypeAnnotator} that adds annotations to a type based on the content of the
   * type itself.
   *
   * <p>Subclasses can override this method. The default type annotator is a {@link
   * ListTypeAnnotator} of the following:
   *
   * <ol>
   *   <li>{@link IrrelevantTypeAnnotator}: Adds top to types not listed in the {@code @}{@link
   *       RelevantJavaTypes} annotation on the checker.
   *   <li>{@link PropagationTypeAnnotator}: Propagates annotations onto wildcards.
   * </ol>
   *
   * @return a type annotator
   */
  protected TypeAnnotator createTypeAnnotator() {
    List<TypeAnnotator> typeAnnotators = new ArrayList<>(1);
    if (relevantJavaTypes != null) {
      typeAnnotators.add(new IrrelevantTypeAnnotator(this));
    }
    typeAnnotators.add(new PropagationTypeAnnotator(this));
    return new ListTypeAnnotator(typeAnnotators);
  }

  /**
   * Returns the annotations that should appear on the given irrelevant Java type. If the type is
   * relevant, this method's behavior is undefined.
   *
   * @param tm an irrelevant Java type
   * @return the annotations that should appear on the given irrelevant Java type
   */
  public AnnotationMirrorSet annotationsForIrrelevantJavaType(TypeMirror tm) {
    return getQualifierHierarchy().getTopAnnotations();
  }

  /**
   * Creates a {@link DefaultQualifierForUseTypeAnnotator}.
   *
   * @return a new {@link DefaultQualifierForUseTypeAnnotator}
   */
  protected DefaultQualifierForUseTypeAnnotator createDefaultForUseTypeAnnotator() {
    return new DefaultQualifierForUseTypeAnnotator(this);
  }

  /**
   * Creates a {@link DefaultForTypeAnnotator}.
   *
   * @return a new {@link DefaultForTypeAnnotator}
   */
  protected DefaultForTypeAnnotator createDefaultForTypeAnnotator() {
    return new DefaultForTypeAnnotator(this);
  }

  /**
   * Returns the {@link DefaultForTypeAnnotator}.
   *
   * @return the {@link DefaultForTypeAnnotator}
   */
  public DefaultForTypeAnnotator getDefaultForTypeAnnotator() {
    return defaultForTypeAnnotator;
  }

  /**
   * Returns the appropriate flow analysis class that is used for the org.checkerframework.dataflow
   * analysis.
   *
   * <p>This implementation uses the checker naming convention to create the appropriate analysis.
   * If no transfer function is found, it returns an instance of {@link CFAnalysis}.
   *
   * <p>Subclasses have to override this method to create the appropriate analysis if they do not
   * follow the checker naming convention.
   *
   * @return the appropriate flow analysis class that is used for the org.checkerframework.dataflow
   *     analysis
   */
  @SuppressWarnings({"unchecked", "rawtypes"})
  protected FlowAnalysis createFlowAnalysis() {

    // Try to reflectively load the visitor.
    Class<?> checkerClass = checker.getClass();

    while (checkerClass != BaseTypeChecker.class) {
      FlowAnalysis result =
          BaseTypeChecker.invokeConstructorFor(
              BaseTypeChecker.getRelatedClassName(checkerClass, "Analysis"),
              new Class<?>[] {BaseTypeChecker.class, this.getClass()},
              new Object[] {checker, this});
      if (result != null) {
        return result;
      }
      checkerClass = checkerClass.getSuperclass();
    }

    // If an analysis couldn't be loaded reflectively, return the default.
    return (FlowAnalysis) new CFAnalysis(checker, (GenericAnnotatedTypeFactory) this);
  }

  /**
   * Returns the appropriate transfer function that is used for the given
   * org.checkerframework.dataflow analysis.
   *
   * <p>This implementation uses the checker naming convention to create the appropriate transfer
   * function. If no transfer function is found, it returns an instance of {@link CFTransfer}.
   *
   * <p>Subclasses have to override this method to create the appropriate transfer function if they
   * do not follow the checker naming convention.
   *
   * @param analysis a dataflow analysis
   * @return a new transfer function
   */
  // A more precise type for the parameter would be FlowAnalysis, which
  // is the type parameter bounded by the current parameter type CFAbstractAnalysis<Value, Store,
  // TransferFunction>.
  // However, we ran into issues in callers of the method if we used that type.
  public TransferFunction createFlowTransferFunction(
      CFAbstractAnalysis<Value, Store, TransferFunction> analysis) {

    // Try to reflectively load the visitor.
    Class<?> checkerClass = checker.getClass();

    while (checkerClass != BaseTypeChecker.class) {
      TransferFunction result =
          BaseTypeChecker.invokeConstructorFor(
              BaseTypeChecker.getRelatedClassName(checkerClass, "Transfer"),
              new Class<?>[] {analysis.getClass()},
              new Object[] {analysis});
      if (result != null) {
        return result;
      }
      checkerClass = checkerClass.getSuperclass();
    }

    // If a transfer function couldn't be loaded reflectively, return the default.
    @SuppressWarnings("unchecked")
    TransferFunction ret =
        (TransferFunction)
            new CFTransfer((CFAbstractAnalysis<CFValue, CFStore, CFTransfer>) analysis);
    return ret;
  }

  /**
   * Creates a {@link DependentTypesHelper} and returns it. Use {@link #getDependentTypesHelper} to
   * access the value.
   *
   * @return a new {@link DependentTypesHelper}
   */
  protected DependentTypesHelper createDependentTypesHelper() {
    return new DependentTypesHelper(this);
  }

  /**
   * Returns the DependentTypesHelper.
   *
   * @return the DependentTypesHelper
   */
  public DependentTypesHelper getDependentTypesHelper() {
    return dependentTypesHelper;
  }

  /**
   * Creates a {@link ContractsFromMethod} and returns it.
   *
   * @return a new {@link ContractsFromMethod}
   */
  protected ContractsFromMethod createContractsFromMethod() {
    return new ContractsFromMethod(this);
  }

  /**
   * Returns the helper for method pre- and postconditions.
   *
   * @return the helper for method pre- and postconditions
   */
  public ContractsFromMethod getContractsFromMethod() {
    return contractsUtils;
  }

  @Override
  protected List<AnnotatedTypeMirror> getExplicitNewClassClassTypeArgs(NewClassTree newClassTree) {
    List<AnnotatedTypeMirror> superResult = super.getExplicitNewClassClassTypeArgs(newClassTree);
    for (AnnotatedTypeMirror superR : superResult) {
      dependentTypesHelper.atExpression(superR, newClassTree);
    }
    return superResult;
  }

  @Override
  public AnnotationMirrorSet getExplicitNewClassAnnos(NewClassTree newClassTree) {
    AnnotationMirrorSet superResult = super.getExplicitNewClassAnnos(newClassTree);
    AnnotatedTypeMirror dummy = getAnnotatedNullType(superResult);
    dependentTypesHelper.atExpression(dummy, newClassTree);
    return dummy.getPrimaryAnnotations();
  }

  /**
   * Creates {@link QualifierDefaults}, which handles checker-specified defaults, and initializes
   * the created {@link QualifierDefaults}. Subclasses should override {@link
   * GenericAnnotatedTypeFactory#addCheckedCodeDefaults(QualifierDefaults defs)} to add more
   * defaults or use different defaults.
   *
   * @return the QualifierDefaults object
   */
  // TODO: When changing this method, also look into
  // {@link
  // org.checkerframework.common.wholeprograminference.WholeProgramInferenceScenesHelper#shouldIgnore}.
  // Both methods should have some functionality merged into a single location.
  // See Issue 683
  // https://github.com/typetools/checker-framework/issues/683
  protected final QualifierDefaults createAndInitQualifierDefaults() {
    QualifierDefaults defs = createQualifierDefaults();
    addCheckedCodeDefaults(defs);
    addCheckedStandardDefaults(defs);
    addUncheckedStandardDefaults(defs);
    checkForDefaultQualifierInHierarchy(defs);

    return defs;
  }

  /**
   * Creates {@link QualifierDefaults}, which handles checker-specified defaults. Subclasses
   * override this method to provide a different {@code QualifierDefaults} implementation.
   *
   * @return a new QualifierDefaults
   */
  protected QualifierDefaults createQualifierDefaults() {
    return new QualifierDefaults(elements, this);
  }

  /**
   * Returns true if the conservative defaults for unchecked code apply to the given element. See
   * {@link QualifierDefaults#applyConservativeDefaults}.
   *
   * @param elt an element
   * @return true if the conservative defaults for unchecked code apply to {@code elt}
   */
  public boolean applyConservativeDefaults(Element elt) {
    return defaults.applyConservativeDefaults(elt);
  }

  /**
   * Creates and returns a string containing the number of qualifiers and the canonical class names
   * of each qualifier that has been added to this checker's supported qualifier set. The names are
   * alphabetically sorted.
   *
   * @return a string containing the number of qualifiers and canonical names of each qualifier
   */
  protected final String getSortedQualifierNames() {
    Set<Class<? extends Annotation>> stq = getSupportedTypeQualifiers();
    if (stq.isEmpty()) {
      return "No qualifiers examined";
    }
    if (stq.size() == 1) {
      return "1 qualifier examined: " + stq.iterator().next().getCanonicalName();
    }

    // Create a list of the supported qualifiers and sort the list alphabetically
    List<Class<? extends Annotation>> sortedSupportedQuals = new ArrayList<>(stq);
    sortedSupportedQuals.sort(Comparator.comparing(Class::getCanonicalName));

    // display the number of qualifiers as well as the names of each qualifier.
    StringJoiner sj =
        new StringJoiner(", ", sortedSupportedQuals.size() + " qualifiers examined: ", "");
    for (Class<? extends Annotation> qual : sortedSupportedQuals) {
      sj.add(qual.getCanonicalName());
    }
    return sj.toString();
  }

  /**
   * Adds default qualifiers for type-checked code by reading {@link DefaultFor} and {@link
   * DefaultQualifierInHierarchy} meta-annotations. Subclasses can override this method to add
   * defaults that cannot be specified with a {@link DefaultFor} or {@link
   * DefaultQualifierInHierarchy} meta-annotation.
   *
   * @param defs the QualifierDefaults object to which defaults are added
   */
  protected void addCheckedCodeDefaults(QualifierDefaults defs) {
    // Add defaults from @DefaultFor and @DefaultQualifierInHierarchy
    for (Class<? extends Annotation> qual : getSupportedTypeQualifiers()) {
      DefaultFor defaultFor = qual.getAnnotation(DefaultFor.class);
      if (defaultFor != null) {
        TypeUseLocation[] locations = defaultFor.value();
        defs.addCheckedCodeDefaults(AnnotationBuilder.fromClass(elements, qual), locations);
      }

      if (qual.getAnnotation(DefaultQualifierInHierarchy.class) != null) {
        defs.addCheckedCodeDefault(
            AnnotationBuilder.fromClass(elements, qual), TypeUseLocation.OTHERWISE);
      }
    }
  }

  /**
   * Adds the standard CLIMB defaults that do not conflict with previously added defaults.
   *
   * @param defs {@link QualifierDefaults} object to which defaults are added
   */
  protected void addCheckedStandardDefaults(QualifierDefaults defs) {
    if (this.everUseFlow) {
      defs.addClimbStandardDefaults();
    }
  }

  /**
   * Adds standard unchecked defaults that do not conflict with previously added defaults.
   *
   * @param defs {@link QualifierDefaults} object to which defaults are added
   */
  protected void addUncheckedStandardDefaults(QualifierDefaults defs) {
    defs.addUncheckedStandardDefaults();
  }

  /**
   * Checks that a default qualifier (in at least one hierarchy) has been set and issues an error if
   * not.
   *
   * @param defs {@link QualifierDefaults} object to check
   */
  protected void checkForDefaultQualifierInHierarchy(QualifierDefaults defs) {
    if (!defs.hasDefaultsForCheckedCode()) {
      throw new BugInCF(
          "GenericAnnotatedTypeFactory.createQualifierDefaults:"
              + " @DefaultQualifierInHierarchy or @DefaultFor(TypeUseLocation.OTHERWISE)"
              + " not found. Every checker must specify a default qualifier. "
              + getSortedQualifierNames());
    }

    // If a default unchecked code qualifier isn't specified, the defaults
    // for checked code will be used.
  }

  /**
   * Creates the {@link QualifierPolymorphism} instance which supports the QualifierPolymorphism
   * mechanism.
   *
   * @return the QualifierPolymorphism instance to use
   */
  protected QualifierPolymorphism createQualifierPolymorphism() {
    return new DefaultQualifierPolymorphism(processingEnv, this);
  }

  /**
   * Returns the current {@link QualifierPolymorphism} instance which supports the
   * QualifierPolymorphism mechanism.
   *
   * @return the QualifierPolymorphism instance to use
   */
  public QualifierPolymorphism getQualifierPolymorphism() {
    return this.poly;
  }

  // **********************************************************************
  // Factory Methods for the appropriate annotator classes
  // **********************************************************************

  @Override
  protected void postDirectSuperTypes(
      AnnotatedTypeMirror type, List<? extends AnnotatedTypeMirror> supertypes) {
    super.postDirectSuperTypes(type, supertypes);
    if (type.getKind() == TypeKind.DECLARED) {
      for (AnnotatedTypeMirror supertype : supertypes) {
        Element elt = ((DeclaredType) supertype.getUnderlyingType()).asElement();
        addComputedTypeAnnotations(elt, supertype);
      }
    }
  }

  /**
   * Returns the primary annotation with {@code clazz} on {@code expression}'s type, at a particular
   * location. The returned annotation might be null even if the expression should have a primary
   * annotation of {@code clazz}. This is because {@link JavaExpression}s do not always have enough
   * information to get an annotated type.
   *
   * <p>This method should only be used if a tree, element, or node is not available for {@code
   * expression}. Use {@link #getAnnotatedType(Tree)} or {@link #getAnnotatedType(Element)} instead.
   *
   * @param expression the expression for which the annotation is returned
   * @param tree current tree
   * @param path location at which expression is evaluated
   * @param clazz the annotation class for which to look
   * @return the annotation of {@code clazz} on {@code expression}'s type, or null if one does not
   *     exist or if {@code expression} does not have enough information to get the annotated type
   * @throws JavaExpressionParseException thrown if the expression cannot be parsed
   */
  public @Nullable AnnotationMirror getAnnotationFromJavaExpressionString(
      String expression, Tree tree, TreePath path, Class<? extends Annotation> clazz)
      throws JavaExpressionParseException {
    JavaExpression expressionObj = parseJavaExpressionString(expression, path);
    return getAnnotationFromJavaExpression(expressionObj, tree, clazz);
  }

  /**
   * Returns the primary annotation with {@code clazz} on {@code expr}'s type, at a particular
   * location. The returned annotation might be null even if the expression should have a primary
   * annotation of {@code clazz}. This is because {@link JavaExpression}s do not always have enough
   * information to get an annotated type.
   *
   * <p>This method should only be used if a tree, element, or node is not available for {@code
   * expr}. Use {@link #getAnnotatedType(Tree)} or {@link #getAnnotatedType(Element)} instead.
   *
   * @param expr the expression for which the annotation is returned
   * @param tree current tree
   * @param clazz the annotation class for which to look
   * @return the annotation of {@code clazz} on {@code expr}'s type, or null if one does not exist
   *     or if {@code expr} does not have enough information to get the annotated type
   */
  public @Nullable AnnotationMirror getAnnotationFromJavaExpression(
      JavaExpression expr, Tree tree, Class<? extends Annotation> clazz) {
    return getAnnotationByClass(getAnnotationsFromJavaExpression(expr, tree), clazz);
  }

  /**
   * Returns the primary annotations on an expression, at a particular location. The returned set of
   * annotations might be empty even if the expression should have primary annotations. This is
   * because {@link JavaExpression}s do not always have enough information to get an annotated type.
   *
   * <p>This method should only be used if a tree, element, or node is not available for {@code
   * expr}. Use {@link #getAnnotatedType(Tree)} or {@link #getAnnotatedType(Element)} instead.
   *
   * @param expr the expression for which the annotations are returned
   * @param tree current tree
   * @return the annotations on the expression. Might be empty if {@code expr} does not have enough
   *     information to get the annotated type.
   */
  public AnnotationMirrorSet getAnnotationsFromJavaExpression(JavaExpression expr, Tree tree) {

    // Look in the store
    if (CFAbstractStore.canInsertJavaExpression(expr)) {
      Store store = getStoreBefore(tree);
      // `store` can be null if the tree is in a field initializer.
      if (store != null) {
        Value value = store.getValue(expr);
        if (value != null) {
          return value.getAnnotations();
        }
      }
    }

    // Look in the type factory, if not found in the store.
    if (expr instanceof LocalVariable lv) {
      Element ele = lv.getElement();
      // Because of
      // https://github.com/eisop/checker-framework/issues/14
      // and the workaround in
      // org.checkerframework.framework.type.ElementAnnotationApplier.applyInternal
      // The annotationMirror may not contain all explicitly written annotations.
      return getAnnotatedType(ele).getPrimaryAnnotations();
    } else if (expr instanceof FieldAccess fa) {
      Element ele = fa.getField();
      return getAnnotatedType(ele).getPrimaryAnnotations();
    } else {
      return AnnotationMirrorSet.emptySet();
    }
  }

  /**
   * Produces the JavaExpression as if {@code expression} were written at {@code currentPath}.
   *
   * @param expression a Java expression
   * @param currentPath the current path
   * @return the JavaExpression associated with expression on currentPath
   * @throws JavaExpressionParseException thrown if the expression cannot be parsed
   */
  public JavaExpression parseJavaExpressionString(String expression, TreePath currentPath)
      throws JavaExpressionParseException {
    return StringToJavaExpression.atPath(expression, currentPath, checker);
  }

  /**
   * Produces the JavaExpression and offset associated with an expression. For instance, "n+1" has
   * no associated JavaExpression, but this method produces a pair of a JavaExpression (for "n") and
   * an offset ("1").
   *
   * @param expression a Java expression, possibly with a constant offset
   * @param currentPath location at which expression is evaluated
   * @return the JavaExpression and offset for the given expression
   * @throws JavaExpressionParseException thrown if the expression cannot be parsed
   */
  public JavaExpressionAndOffset getExpressionAndOffsetFromJavaExpressionString(
      String expression, TreePath currentPath) throws JavaExpressionParseException {
    ExpressionAndOffset p = getExpressionAndOffset(expression);
    JavaExpression r = parseJavaExpressionString(p.expression(), currentPath);
    return new JavaExpressionAndOffset(r, p.offset());
  }

  /**
   * A Java expression and a constant offset that is added to it.
   *
   * @param expression a Java expression
   * @param offset a constant offset, as a string; "0" means no offset
   */
  public record JavaExpressionAndOffset(JavaExpression expression, String offset) {}

  /**
   * Returns the annotation mirror from dataflow for {@code expression}.
   *
   * <p>This will output a different annotation than {@link
   * #getAnnotationFromJavaExpressionString(String, Tree, TreePath, Class)}, because if the
   * specified annotation isn't found in the store, the type from the factory is used.
   *
   * @param expression a Java expression
   * @param tree the tree at the location to parse the expression
   * @param currentPath location at which expression is evaluated
   * @throws JavaExpressionParseException thrown if the expression cannot be parsed
   * @return an AnnotationMirror representing the type in the store at the given location from this
   *     type factory's type system, or null if one is not available
   */
  public @Nullable AnnotationMirror getAnnotationMirrorFromJavaExpressionString(
      String expression, Tree tree, TreePath currentPath) throws JavaExpressionParseException {
    JavaExpression je = parseJavaExpressionString(expression, currentPath);
    if (je == null || !CFAbstractStore.canInsertJavaExpression(je)) {
      return null;
    }
    Store store = getStoreBefore(tree);
    if (store == null) {
      return null;
    }
    Value value = store.getValue(je);
    return value != null ? value.getAnnotations().first() : null;
  }

  /**
   * Returns true if the {@code exprTree} is unreachable. This is a conservative estimate and might
   * return {@code false} even though the {@code exprTree} is unreachable.
   *
   * @param exprTree an expression tree
   * @return true if the {@code exprTree} is unreachable
   */
  public boolean isUnreachable(ExpressionTree exprTree) {
    if (!everUseFlow) {
      return false;
    }
    Set<Node> nodes = getNodesForTree(exprTree);
    if (nodes == null) {
      // Dataflow has no any information about the tree, so conservatively consider the tree
      // reachable.
      return false;
    }
    for (Node n : nodes) {
      if (n.getTree() != null && reachableNodes.contains(n.getTree())) {
        return false;
      }
    }
    // None of the corresponding nodes is reachable, so this tree is dead.
    return true;
  }

  /**
   * Tracks the state of org.checkerframework.dataflow analysis scanning for each class tree in the
   * compilation unit.
   */
  protected enum ScanState {
    /** Dataflow analysis in progress. */
    IN_PROGRESS,
    /** Dataflow analysis finished. */
    FINISHED
  }

  /** Map from ClassTree to their dataflow analysis state. */
  protected final Map<ClassTree, ScanState> scannedClasses = new HashMap<>();

  /**
   * A set of trees whose corresponding nodes are reachable. This is not an exhaustive set of
   * reachable trees. Use {@link #isUnreachable(ExpressionTree)} instead of this set directly.
   *
   * <p>This cannot be a set of Nodes, because two LocalVariableNodes are equal if they have the
   * same name but represent different uses of the variable. So instead of storing Nodes, it stores
   * the result of {@code Node#getTree}.
   */
  private final Set<Tree> reachableNodes = new HashSet<>();

  /**
   * The merged result of all the analyses performed in the current compilation unit. Invariant:
   *
   * <pre>
   *  scannedClasses.get(c) == FINISHED for some class c &rArr; flowResult != null
   * </pre>
   *
   * Note that flowResult contains analysis results for Trees from multiple classes which are
   * produced by multiple calls to performFlowAnalysisForClass.
   */
  protected @MonotonicNonNull AnalysisResult<Value, Store> flowResult;

  /**
   * A mapping from methods (or other code blocks) to their regular exit store (used to check
   * postconditions).
   */
  protected final IdentityHashMap<Tree, Store> regularExitStores;

  /** A mapping from methods (or other code blocks) to their exceptional exit store. */
  protected final IdentityHashMap<Tree, Store> exceptionalExitStores;

  /** A mapping from methods to a list with all return statements and the corresponding store. */
  protected final IdentityHashMap<MethodTree, List<ReturnStatementStore<Value, Store>>>
      returnStatementStores;

  /** A mapping from a method invocation to its corresponding store. */
  protected IdentityHashMap<MethodInvocationTree, Store> methodInvocationStores;

  /**
   * Returns the regular exit store for a method or another code block (such as static
   * initializers). Returns {@code null} if there is no such store. This can happen because the
   * method cannot exit through the regular exit block, or it is abstract or in an interface.
   *
   * @param tree a MethodTree or other code block, such as a static initializer
   * @return the regular exit store, or {@code null}
   */
  public @Nullable Store getRegularExitStore(Tree tree) {
    if (regularExitStores == null) {
      if (tree instanceof MethodTree mt) {
        if (mt.getBody() == null) {
          // No body: the method is abstract or in an interface
          return null;
        }
      }
      throw new BugInCF("regularExitStores==null for [" + tree.getClass() + "]" + tree);
    }
    return regularExitStores.get(tree);
  }

  /**
   * Returns the exceptional exit store for a method or another code block (such as static
   * initializers).
   *
   * @param tree a MethodTree or other code block, such as a static initializer
   * @return the exceptional exit store, or {@code null}, if there is no such store
   */
  public @Nullable Store getExceptionalExitStore(Tree tree) {
    return exceptionalExitStores.get(tree);
  }

  /**
   * Returns a list of all return statements of {@code methodTree} paired with their corresponding
   * {@link TransferResult}. If {@code methodTree} has no return statement, then the empty list is
   * returned.
   *
   * @param methodTree method whose return statements should be returned
   * @return a list of all return statements of {@code methodTree} paired with their corresponding
   *     {@link TransferResult} or an empty list if {@code methodTree} has no return statements
   */
  public List<ReturnStatementStore<Value, Store>> getReturnStatementStores(MethodTree methodTree) {
    List<ReturnStatementStore<Value, Store>> result = returnStatementStores.get(methodTree);
    assert result != null : "@AssumeAssertion(nullness): methodTree was analyzed";
    return result;
  }

  /**
   * Returns the store immediately before a given {@link Tree}.
   *
   * @param tree the tree
   * @return the store immediately before a given {@link Tree}
   */
  public @Nullable Store getStoreBefore(Tree tree) {
    if (analysis.isRunning()) {
      return analysis.getStoreBefore(tree, flowResultAnalysisCaches);
    }
    return flowResult.getStoreBefore(tree);
  }

  /**
   * Returns the regular store for a given block.
   *
   * @param block a block whose regular store to return; this factory's dataflow analysis must
   *     already have reached it
   * @return the regular store of {@code block}
   */
  public Store getRegularStore(Block block) {
    return getInput(block).getRegularStore();
  }

  /**
   * Returns the transfer input of the given block: from the analysis if it is running, or else from
   * the result of the analysis.
   *
   * @param block a block whose transfer input to return; this factory's dataflow analysis must
   *     already have reached it
   * @return the transfer input of {@code block}
   */
  public TransferInput<Value, Store> getInput(Block block) {
    TransferInput<Value, Store> input;
    if (!analysis.isRunning()) {
      assert flowResult != null : "@AssumeAssertion(nullness): dataflow analysis has completed";
      input = flowResult.getInput(block);
    } else {
      input = analysis.getInput(block);
    }
    assert input != null : "@AssumeAssertion(nullness): block was analyzed";
    return input;
  }

  /**
   * Returns the store immediately before a given node.
   *
   * @param node a node whose pre-store to return
   * @return the store immediately before {@code node}
   */
  public @Nullable Store getStoreBefore(Node node) {
    if (analysis.isRunning()) {
      return analysis.getStoreBefore(node, flowResultAnalysisCaches);
    }
    return flowResult.getStoreBefore(node);
  }

  /**
   * Returns the store immediately after a given tree.
   *
   * <p>Might return null; for example, after a {@code return} statement.
   *
   * @param tree the tree whose post-store to return
   * @return the store immediately after a given tree
   */
  public @Nullable Store getStoreAfter(Tree tree) {
    if (analysis.isRunning()) {
      return analysis.getStoreAfter(tree, flowResultAnalysisCaches);
    }
    return flowResult.getStoreAfter(tree);
  }

  /**
   * Returns the store immediately after a given {@link Node}.
   *
   * @param node node after which the store is returned
   * @return the store immediately after a given {@link Node}
   */
  public Store getStoreAfter(Node node) {
    if (analysis.isRunning()) {
      return analysis.getStoreAfter(node, flowResultAnalysisCaches);
    }
    return flowResult.getStoreAfter(node);
  }

  /**
   * See {@link org.checkerframework.dataflow.analysis.AnalysisResult#getNodesForTree(Tree)}.
   *
   * @param tree a tree
   * @return the {@link Node}s for a given {@link Tree}
   * @see org.checkerframework.dataflow.analysis.AnalysisResult#getNodesForTree(Tree)
   */
  public @Nullable Set<Node> getNodesForTree(Tree tree) {
    return flowResult.getNodesForTree(tree);
  }

  /**
   * Returns the first {@link Node} for a given {@link Tree} that has class {@code kind}.
   *
   * <p>You probably don't want to use this function: iterate over the result of {@link
   * #getNodesForTree(Tree)} yourself or ask for a conservative approximation of the store using
   * {@link #getStoreBefore(Tree)} or {@link #getStoreAfter(Tree)}. This method is for code that
   * uses a {@link Node} in a rather unusual way. Callers should probably be rewritten to not use a
   * {@link Node} at all.
   *
   * @param <T> the class of the node to return
   * @param tree a tree in which to search for a node of class {@code kind}
   * @param kind the class of the node to return
   * @return the first {@link Node} for a given {@link Tree} that has class {@code kind}
   * @see #getNodesForTree(Tree)
   * @see #getStoreBefore(Tree)
   * @see #getStoreAfter(Tree)
   */
  public <T extends Node> @Nullable T getFirstNodeOfKindForTree(Tree tree, Class<T> kind) {
    Set<Node> nodes = getNodesForTree(tree);
    for (Node node : nodes) {
      if (node.getClass() == kind) {
        return kind.cast(node);
      }
    }
    return null;
  }

  /**
   * Returns the value of effectively final local variables.
   *
   * @return the value of effectively final local variables
   */
  public Map<VariableElement, Value> getFinalLocalValues() {
    return flowResult.getFinalLocalValues();
  }

  /**
   * A class tree and the store to use when analyzing it.
   *
   * @param <S> the store type used in the analysis
   * @param classTree a class tree
   * @param store the store captured where {@code classTree} is declared, or null if there is none
   */
  public record ClassAndStore<S>(ClassTree classTree, @Nullable S store) {}

  /**
   * A lambda and the store to use when analyzing it.
   *
   * @param <S> the store type used in the analysis
   * @param lambda a lambda
   * @param store the store captured where {@code lambda} is declared, or null if the lambda is
   *     unreachable
   */
  public record LambdaAndStore<S>(LambdaExpressionTree lambda, @Nullable S store) {}

  /**
   * Performs an org.checkerframework.dataflow analysis over a single class tree and its nested
   * classes.
   *
   * @param classTree the class to analyze
   */
  protected void performFlowAnalysisForClass(ClassTree classTree) {
    if (flowResult == null) {
      this.regularExitStores.clear();
      this.exceptionalExitStores.clear();
      this.returnStatementStores.clear();
      this.flowResult = new AnalysisResult<>(flowResultAnalysisCaches);
    }

    // no need to scan annotations
    if (classTree.getKind() == Tree.Kind.ANNOTATION_TYPE) {
      // Mark finished so that default annotations will be applied.
      scannedClasses.put(classTree, ScanState.FINISHED);
      return;
    }

    // class trees and their initial stores
    Queue<ClassAndStore<Store>> classQueue = new ArrayDeque<>();
    List<FieldInitialValue<Value>> fieldValues = new ArrayList<>();

    // No captured store for top-level classes.
    classQueue.add(new ClassAndStore<>(classTree, null));

    while (!classQueue.isEmpty()) {
      ClassAndStore<Store> qel = classQueue.remove();
      ClassTree ct = qel.classTree();
      Store capturedStore = qel.store();
      scannedClasses.put(ct, ScanState.IN_PROGRESS);

      TreePath preTreePath = getVisitorTreePath();

      // Don't call AnnotatedTypeFactory#getPath, because it uses visitorTreePath.
      setVisitorTreePath(TreePath.getPath(this.root, ct));

      // start with the captured store as initialization store
      initializationStaticStore = capturedStore;
      initializationStore = capturedStore;

      // The store is null if the lambda is unreachable.
      Queue<LambdaAndStore<Store>> lambdaQueue = new ArrayDeque<>();

      // Queue up classes (for top-level `while` loop) and methods (for within this `try`
      // construct); analyze top-level blocks and variable initializers as they are
      // encountered.
      try {
        List<CFGMethod> methods = new ArrayList<>();
        List<? extends Tree> members = ct.getMembers();
        if (!Ordering.from(sortVariablesFirst).isOrdered(members)) {
          members = new ArrayList<>(members);
          // Process variables before methods, so all field initializers are observed
          // before the constructor is analyzed and reports uninitialized variables.
          members.sort(sortVariablesFirst);
        }
        for (Tree m : members) {
          switch (m.getKind()) {
            case CLASS, RECORD, ANNOTATION_TYPE, INTERFACE, ENUM ->
                // Visit inner and nested class trees.
                // TODO: Use no store for them? What can be captured?
                classQueue.add(new ClassAndStore<>((ClassTree) m, capturedStore));
            case METHOD -> {
              MethodTree mt = (MethodTree) m;

              // Skip abstract and native methods because they have no body.
              Set<Modifier> flags = mt.getModifiers().getFlags();
              if (flags.contains(Modifier.ABSTRACT) || flags.contains(Modifier.NATIVE)) {
                break;
              }
              // Abstract methods in an interface have a null body but do not have an
              // ABSTRACT flag.
              if (mt.getBody() == null) {
                break;
              }

              // Wait with scanning the method until all other members
              // have been processed.
              CFGMethod method = new CFGMethod(mt, ct);
              methods.add(method);
            }
            case VARIABLE -> {
              // A top-level variable is a field.
              VariableTree vt = (VariableTree) m;
              ExpressionTree initializer = vt.getInitializer();
              AnnotatedTypeMirror declaredType = getAnnotatedTypeLhs(vt);
              Value declaredValue = analysis.createAbstractValue(declaredType);
              FieldAccess fieldExpr = (FieldAccess) JavaExpression.fromVariableTree(vt);
              // analyze initializer if present
              Value initializerValue = null;
              if (initializer != null) {
                boolean isStatic = vt.getModifiers().getFlags().contains(Modifier.STATIC);
                ControlFlowGraph cfg =
                    analyze(
                        classQueue,
                        lambdaQueue,
                        new CFGStatement(vt, ct),
                        fieldValues,
                        null,
                        /* isInitializationCode= */ true,
                        /* updateInitializationStore= */ true,
                        isStatic,
                        capturedStore);
                postAnalyze(cfg);
                initializerValue = flowResult.getValue(initializer);
              }
              fieldValues.add(new FieldInitialValue<>(fieldExpr, declaredValue, initializerValue));
            }
            case BLOCK -> {
              BlockTree b = (BlockTree) m;
              ControlFlowGraph cfg =
                  analyze(
                      classQueue,
                      lambdaQueue,
                      new CFGStatement(b, ct),
                      fieldValues,
                      null,
                      true,
                      true,
                      b.isStatic(),
                      capturedStore);
              postAnalyze(cfg);
            }
            default -> throw new BugInCF("Unexpected member: " + m.getKind());
          }
        }

        // Now analyze all methods.
        // TODO: at this point, we don't have any information about
        // fields of superclasses.
        for (CFGMethod method : methods) {
          performFlowAnalysisForMethod(ct, method, classQueue, fieldValues, capturedStore);
        }

        while (!lambdaQueue.isEmpty()) {
          LambdaAndStore<Store> lambdaPair = lambdaQueue.remove();
          @SuppressWarnings("nullness:argument") // the lambda is in the current compilation unit
          MethodTree mt =
              (MethodTree)
                  TreePathUtil.enclosingOfKind(getPath(lambdaPair.lambda()), Tree.Kind.METHOD);
          ControlFlowGraph cfg =
              analyze(
                  classQueue,
                  lambdaQueue,
                  new CFGLambda(lambdaPair.lambda(), ct, mt),
                  fieldValues,
                  null,
                  false,
                  false,
                  false,
                  lambdaPair.store());
          postAnalyze(cfg);
        }

        // By convention, we store the static initialization store as the regular exit
        // store of the class node, so that it can later be used to check
        // that all fields are initialized properly.
        // See InitializationVisitor.visitClass().
        if (initializationStaticStore == null) {
          regularExitStores.put(ct, emptyStore);
        } else {
          regularExitStores.put(ct, initializationStaticStore);
        }
      } finally {
        setVisitorTreePath(preTreePath);
      }

      scannedClasses.put(ct, ScanState.FINISHED);
    }
  }

  /**
   * Analyzes {@code method} and all lambdas contained within it.
   *
   * @param classTree class tree containing {@code method}
   * @param method method to analyze
   * @param classQueue classes found within {@code method} are added to this queue
   * @param fieldValues the abstract values for all fields of the same class
   * @param capturedStore the input Store to use
   */
  private void performFlowAnalysisForMethod(
      ClassTree classTree,
      CFGMethod method,
      Queue<ClassAndStore<Store>> classQueue,
      List<FieldInitialValue<Value>> fieldValues,
      @Nullable Store capturedStore) {
    // Each value is a list containing one element for each `return` statement in the lambda (which
    // is the map key).
    Map<LambdaExpressionTree, List<AnnotationMirrorSet>> lambdaToResultTypes = new HashMap<>();
    Map<LambdaExpressionTree, ControlFlowGraph> lambdaToCFG = new HashMap<>();
    ControlFlowGraph methodCFG = null;
    MethodTree methodTree = method.getMethod();

    boolean isConstructor = TreeUtils.isConstructor(method.getMethod());

    // Analyze `method` and all lambdas contained in `method` until the type of the lambda result
    // expressions do not change.
    boolean firstIteration = true;
    while (true) {
      Queue<ClassAndStore<Store>> classQueueInMethod = new ArrayDeque<>();
      Queue<LambdaAndStore<Store>> lambdaQueueInMethod = new ArrayDeque<>();
      methodCFG =
          analyze(
              classQueueInMethod,
              lambdaQueueInMethod,
              method,
              fieldValues,
              methodCFG,
              isConstructor,
              /* updateInitializationStore= */ false,
              /* isStatic= */ false,
              capturedStore);
      boolean anyLambdaResultChanged = false;
      while (!lambdaQueueInMethod.isEmpty()) {
        LambdaAndStore<Store> lambdaPair = lambdaQueueInMethod.remove();
        LambdaExpressionTree lambda = lambdaPair.lambda();
        ControlFlowGraph cfgLambda =
            analyze(
                classQueueInMethod,
                lambdaQueueInMethod,
                new CFGLambda(lambda, classTree, methodTree),
                fieldValues,
                lambdaToCFG.get(lambda),
                /* isInitializationCode= */ false,
                /* updateInitializationStore= */ false,
                /* isStatic= */ false,
                lambdaPair.store());
        lambdaToCFG.put(lambda, cfgLambda);

        List<AnnotationMirrorSet> returnedExpressionAnnos =
            CollectionsP.mapList(
                tree -> getAnnotatedType(tree).getPrimaryAnnotations(),
                TreeUtils.getReturnedExpressions(lambda));
        List<AnnotationMirrorSet> prevReturnedExpressionAnnos = lambdaToResultTypes.get(lambda);
        if (prevReturnedExpressionAnnos == null
            || !prevReturnedExpressionAnnos.equals(returnedExpressionAnnos)) {
          anyLambdaResultChanged = true;
        }
        lambdaToResultTypes.put(lambda, returnedExpressionAnnos);
      }

      if (!anyLambdaResultChanged
          || (firstIteration && containsAllVoidLambdas(lambdaToCFG.keySet()))) {
        classQueue.addAll(classQueueInMethod);
        break; // Done with this method.
      } else {
        if (fromExpressionTreeCache != null) {
          // If one cache is not null, then neither are the others.
          fromExpressionTreeCache.clear();
          fromMemberTreeCache.clear();
          fromTypeTreeCache.clear();
        }
        firstIteration = false;
      }
    }
    postAnalyze(methodCFG);
    lambdaToCFG.values().forEach(this::postAnalyze);
  }

  /**
   * Returns true if every lambda in {@code lambdas} has a void return type; otherwise false.
   *
   * @param lambdas lambdas that are all contained within the same method
   * @return true if no lambda has a non-void return type
   */
  private boolean containsAllVoidLambdas(Set<LambdaExpressionTree> lambdas) {
    for (LambdaExpressionTree lambda : lambdas) {
      if (TypesUtils.findFunctionType(TreeUtils.typeOf(lambda), processingEnv)
              .getReturnType()
              .getKind()
          != TypeKind.VOID) {
        // The lambda return type is not void.
        return false;
      }
    }
    return true;
  }

  /**
   * Performs any additional operations after CFG construction, but before dataflow analysis runs on
   * the CFG.
   *
   * <p>This hook is intended for checker-specific setup that needs the CFG before {@link
   * CFAbstractAnalysis#performAnalysis(ControlFlowGraph, List)} is invoked from {@link
   * #analyze(Queue, Queue, UnderlyingAST, List, ControlFlowGraph, boolean, boolean, boolean,
   * CFAbstractStore)}.
   *
   * @param cfg the constructed CFG
   * @param ast the underlying AST for the CFG
   */
  protected void postCFGConstruction(ControlFlowGraph cfg, UnderlyingAST ast) {}

  /** Sorts a list of trees with the variables first. */
  private final Comparator<Tree> sortVariablesFirst =
      (t1, t2) -> {
        boolean variable1 = t1 instanceof VariableTree;
        boolean variable2 = t2 instanceof VariableTree;
        if (variable1 && !variable2) {
          return -1;
        } else if (!variable1 && variable2) {
          return 1;
        } else {
          return 0;
        }
      };

  /**
   * Analyzes the AST {@code ast} and stores the result. Additional operations that should be
   * performed after analysis should be implemented in {@link #postAnalyze(ControlFlowGraph)}.
   *
   * @param classQueue the queue for encountered class trees and their initial stores
   * @param lambdaQueue the queue for encountered lambda expression trees and their initial stores
   * @param ast the AST to analyze
   * @param fieldValues the abstract values for all fields of the same class
   * @param cfg control flow graph to use; if null, one will be created and returned
   * @param isInitializationCode true if we are analyzing a (static/non-static) initializer block of
   *     a class
   * @param updateInitializationStore true if the initialization store should be updated
   * @param isStatic true if we are analyzing a static construct
   * @param capturedStore the input Store to use for captured variables, e.g., in a lambda
   * @return the control flow graph for {@code ast}, which is {@code cfg} if {@code cfg} is non-null
   * @see #postAnalyze(org.checkerframework.dataflow.cfg.ControlFlowGraph)
   */
  protected ControlFlowGraph analyze(
      Queue<ClassAndStore<Store>> classQueue,
      Queue<LambdaAndStore<Store>> lambdaQueue,
      UnderlyingAST ast,
      List<FieldInitialValue<Value>> fieldValues,
      @Nullable ControlFlowGraph cfg,
      boolean isInitializationCode,
      boolean updateInitializationStore,
      boolean isStatic,
      @Nullable Store capturedStore) {
    if (cfg == null) {
      assert root != null
          : "@AssumeAssertion(nullness): dataflow analysis runs on a compilation unit";
      cfg = CFCFGBuilder.build(root, ast, checker, this, processingEnv);
      cfg.getAllNodes(this::isIgnoredExceptionalEdge)
          .forEach(node -> {
            if (node.getTree() != null) {
              reachableNodes.add(node.getTree());
            }
          });
      postCFGConstruction(cfg, ast);
    }
    if (isInitializationCode) {
      Store initStore = !isStatic ? initializationStore : initializationStaticStore;
      if (initStore != null) {
        // we have already seen initialization code and analyzed it, and
        // the analysis ended with the store initStore.
        // use it to start the next analysis.
        transfer.setFixedInitialStore(initStore);
      } else {
        transfer.setFixedInitialStore(capturedStore);
      }
    } else {
      transfer.setFixedInitialStore(capturedStore);
    }
    analysis.performAnalysis(cfg, fieldValues);
    AnalysisResult<Value, Store> result = analysis.getResult();

    // store result
    flowResult.combine(result);
    if (ast.getKind() == UnderlyingAST.Kind.METHOD) {
      // store exit store (for checking postconditions)
      CFGMethod mast = (CFGMethod) ast;
      MethodTree method = mast.getMethod();
      Store regularExitStore = analysis.getRegularExitStore();
      if (regularExitStore != null) {
        regularExitStores.put(method, regularExitStore);
      }
      Store exceptionalExitStore = analysis.getExceptionalExitStore();
      if (exceptionalExitStore != null) {
        exceptionalExitStores.put(method, exceptionalExitStore);
      }
      returnStatementStores.put(method, analysis.getReturnStatementStores());
    } else if (ast.getKind() == UnderlyingAST.Kind.ARBITRARY_CODE) {
      CFGStatement block = (CFGStatement) ast;
      Store regularExitStore = analysis.getRegularExitStore();
      if (regularExitStore != null) {
        regularExitStores.put(block.getCode(), regularExitStore);
      }
      Store exceptionalExitStore = analysis.getExceptionalExitStore();
      if (exceptionalExitStore != null) {
        exceptionalExitStores.put(block.getCode(), exceptionalExitStore);
      }
    } else if (ast.getKind() == UnderlyingAST.Kind.LAMBDA) {
      // TODO: Postconditions?

      CFGLambda block = (CFGLambda) ast;
      Store regularExitStore = analysis.getRegularExitStore();
      if (regularExitStore != null) {
        regularExitStores.put(block.getCode(), regularExitStore);
      }
      Store exceptionalExitStore = analysis.getExceptionalExitStore();
      if (exceptionalExitStore != null) {
        exceptionalExitStores.put(block.getCode(), exceptionalExitStore);
      }
    } else {
      assert false : "Unexpected AST kind: " + ast.getKind();
    }

    if (isInitializationCode && updateInitializationStore) {
      Store newInitStore = analysis.getRegularExitStore();
      if (!isStatic) {
        initializationStore = newInitStore;
      } else {
        initializationStaticStore = newInitStore;
      }
    }

    // add classes declared in CFG
    for (ClassTree cls : cfg.getDeclaredClasses()) {
      classQueue.add(new ClassAndStore<>(cls, getStoreBefore(cls)));
    }
    // add lambdas declared in CFG
    for (LambdaExpressionTree lambda : cfg.getDeclaredLambdas()) {
      lambdaQueue.add(new LambdaAndStore<>(lambda, getStoreBefore(lambda)));
    }
    return cfg;
  }

  /**
   * Returns true if {@code typeMirror} is an exception type that should be ignored.
   *
   * @param typeMirror an exception type
   * @return true if {@code typeMirror} is an exception type that should be ignored
   */
  public boolean isIgnoredExceptionType(TypeMirror typeMirror) {
    return false;
  }

  /**
   * Returns true if this type factory ignores the exceptional edges of {@code node} that are
   * labeled {@code exceptionType}. This type factory does not check code that is reachable only via
   * ignored edges.
   *
   * <p>The default implementation returns the result of {@link #isIgnoredExceptionType} for {@code
   * exceptionType}. If a subclass's analysis overrides {@link
   * org.checkerframework.dataflow.analysis.AbstractAnalysis#isIgnoredExceptionalEdge}, then the
   * subclass must override this method consistently. Otherwise, this type factory checks code for
   * which the analysis has no store.
   *
   * @param node a node that might throw an exception
   * @param exceptionType the label of an exceptional edge of {@code node}
   * @return true if this type factory ignores the exceptional edges of {@code node} that are
   *     labeled {@code exceptionType}
   */
  public boolean isIgnoredExceptionalEdge(Node node, TypeMirror exceptionType) {
    return isIgnoredExceptionType(exceptionType);
  }

  /**
   * Performs any additional operations on a CFG. Called once per CFG, after the CFG has been
   * analyzed by {@link #analyze(Queue, Queue, UnderlyingAST, List, ControlFlowGraph, boolean,
   * boolean, boolean, CFAbstractStore)}. If the CFG is analyzed more than once, this method is
   * still only called one time after the last time the CFG is analyzed. This method can be used to
   * initialize additional state or to perform any analyses that are easier to perform on the CFG
   * instead of the AST.
   *
   * @param cfg the CFG
   * @see #analyze(Queue, Queue, UnderlyingAST, List, ControlFlowGraph, boolean, boolean, boolean,
   *     CFAbstractStore)
   */
  protected void postAnalyze(ControlFlowGraph cfg) {
    handleCFGViz(cfg);
  }

  /** True if handling CFG visualization is necessary. */
  private final boolean handleCFGViz;

  /**
   * Handles the visualization of the CFG, if necessary.
   *
   * @param cfg the CFG
   */
  protected void handleCFGViz(ControlFlowGraph cfg) {
    if (handleCFGViz) {
      getCFGVisualizer().visualizeWithAction(cfg, cfg.getEntryBlock(), analysis);
    }
  }

  /**
   * Returns the type of the left-hand side of an assignment without applying local variable
   * defaults to type variables.
   *
   * <p>The type variables that are types of local variables are defaulted to top so that they can
   * be refined by dataflow. When these types are used as context during type argument inference,
   * this default is too conservative. So this method is used instead of {@link
   * GenericAnnotatedTypeFactory#getAnnotatedTypeLhs(Tree)}.
   *
   * <p>{@link
   * org.checkerframework.framework.util.typeinference8.types.InferenceFactory#assignedToVariable(AnnotatedTypeFactory,
   * Tree)} explains why a different type is used.
   *
   * @param lhsTree left-hand side of an assignment
   * @return AnnotatedTypeMirror of {@code lhsTree}
   */
  public AnnotatedTypeMirror getAnnotatedTypeLhsNoTypeVarDefault(Tree lhsTree) {
    boolean old = this.shouldDefaultTypeVarLocals;
    shouldDefaultTypeVarLocals = false;
    AnnotatedTypeMirror type = getAnnotatedTypeLhs(lhsTree);
    this.shouldDefaultTypeVarLocals = old;
    return type;
  }

  /**
   * Returns the type of the left-hand side of an assignment.
   *
   * <p>The default implementation returns the type without considering dataflow type refinement.
   * Subclasses can override this method and add additional logic for computing the type of a LHS.
   *
   * @param lhsTree left-hand side of an assignment
   * @return AnnotatedTypeMirror of {@code lhsTree}
   */
  public AnnotatedTypeMirror getAnnotatedTypeLhs(Tree lhsTree) {

    if (lhsTree instanceof VariableTree variableTree
        && TreeUtils.isVariableTreeDeclaredUsingVar(variableTree)) {
      // If a variable is declared with var, then the type of the LHS depends on the type of the RHS
      // which requires dataflow to be typed properly.
      return getAnnotatedType(lhsTree);
    }

    AnnotatedTypeMirror res;
    boolean oldUseFlow = useFlow;
    boolean oldShouldCache = shouldCache;
    useFlow = false;
    // Don't cache the result because getAnnotatedType(lhsTree) could
    // be called from elsewhere and would expect flow-sensitive type refinements.
    shouldCache = false;
    switch (lhsTree.getKind()) {
      case VARIABLE, IDENTIFIER, MEMBER_SELECT, ARRAY_ACCESS -> res = getAnnotatedType(lhsTree);
      case PARENTHESIZED ->
          res = getAnnotatedTypeLhs(TreeUtils.withoutParens((ExpressionTree) lhsTree));
      default -> {
        if (TreeUtils.isTypeTree(lhsTree)) {
          // lhsTree is a type tree at the pseudo assignment of a returned expression to
          // declared return type.
          res = getAnnotatedType(lhsTree);
        } else {
          throw new BugInCF(
              "GenericAnnotatedTypeFactory: Unexpected tree passed to"
                  + " getAnnotatedTypeLhs. lhsTree: "
                  + lhsTree
                  + " Tree.Kind: "
                  + lhsTree.getKind());
        }
      }
    }
    useFlow = oldUseFlow;
    shouldCache = oldShouldCache;
    return res;
  }

  /**
   * Returns the type of a varargs array of a method invocation or a constructor invocation. Returns
   * null only if private field {@code useFlow} is false.
   *
   * @param tree a method invocation or a constructor invocation
   * @return AnnotatedTypeMirror of varargs array for a method or constructor invocation {@code
   *     tree}; returns null if private field {@code useFlow} is false
   */
  public @Nullable AnnotatedTypeMirror getAnnotatedTypeVarargsArray(Tree tree) {
    if (!useFlow) {
      return null;
    }

    // Get the synthetic NewArray tree that dataflow creates as the last argument of a call to a
    // vararg method. Do this by getting the MethodInvocationNode to which "tree" maps. The last
    // argument node of the MethodInvocationNode stores the synthetic NewArray tree.
    List<Node> args =
        switch (tree.getKind()) {
          case METHOD_INVOCATION ->
              getFirstNodeOfKindForTree(tree, MethodInvocationNode.class).getArguments();
          case NEW_CLASS ->
              getFirstNodeOfKindForTree(tree, ObjectCreationNode.class).getArguments();
          default -> throw new BugInCF("Unexpected kind of tree: " + tree);
        };

    assert !args.isEmpty() : "Arguments are empty";
    Node varargsArray = args.get(args.size() - 1);
    AnnotatedTypeMirror varargtype = getAnnotatedType(varargsArray.getTree());
    return varargtype;
  }

  /**
   * Returns the type of {@code v + 1} or {@code v - 1} where {@code v} is the expression in the
   * postfixed increment or decrement expression.
   *
   * @param tree a postfixed increment or decrement tree
   * @return AnnotatedTypeMirror of a right-hand side of an assignment for unary operation
   */
  public AnnotatedTypeMirror getAnnotatedTypeRhsUnaryAssign(UnaryTree tree) {
    if (!useFlow) {
      return getAnnotatedType(tree);
    }
    BinaryTree binaryTree = flowResult.getPostfixBinaryTree(tree);
    return getAnnotatedType(binaryTree);
  }

  @Override
  protected ParameterizedExecutableType constructorFromUse(
      NewClassTree tree, boolean inferTypeArgs) {
    ParameterizedExecutableType mType = super.constructorFromUse(tree, inferTypeArgs);
    AnnotatedExecutableType method = mType.executableType();
    dependentTypesHelper.atConstructorInvocation(method, tree);
    return mType;
  }

  @Override
  protected void constructorFromUsePreSubstitution(
      NewClassTree tree, AnnotatedExecutableType type, boolean resolvePolyQuals) {
    if (resolvePolyQuals) {
      poly.resolve(tree, type);
    }
  }

  @Override
  public AnnotatedTypeMirror getMethodReturnType(MethodTree m) {
    AnnotatedTypeMirror returnType = super.getMethodReturnType(m);
    dependentTypesHelper.atMethodBody(returnType, m);
    return returnType;
  }

  @Override
  public void addDefaultAnnotations(AnnotatedTypeMirror type) {
    addAnnotationsFromDefaultForType(null, type);
    typeAnnotator.visit(type, null);
    defaults.annotate((Element) null, type);
  }

  /**
   * This method is final; override {@link #addComputedTypeAnnotations(Tree, AnnotatedTypeMirror,
   * boolean)} instead.
   *
   * <p>{@inheritDoc}
   */
  @Override
  protected final void addComputedTypeAnnotations(Tree tree, AnnotatedTypeMirror type) {
    addComputedTypeAnnotations(tree, type, this.useFlow);
  }

  /**
   * Removes all primary annotations on a copy of the type and calculates the default annotations
   * that apply to the copied type, without type refinements.
   *
   * @param tree tree where the type is used
   * @param type type to determine the defaulted version for
   * @return the annotated type mirror with default annotations
   */
  public AnnotatedTypeMirror getDefaultAnnotations(Tree tree, AnnotatedTypeMirror type) {
    AnnotatedTypeMirror copy = type.deepCopy();
    copy.removePrimaryAnnotations(type.getPrimaryAnnotations());
    addComputedTypeAnnotations(tree, copy, false);
    return copy;
  }

  /**
   * Like {@link #getDefaultAnnotations(Tree, AnnotatedTypeMirror)}.
   *
   * <p>For use ONLY by the {@code -AwarnRedundantAnnotations} command-line option. Might add fewer
   * annotations than {@link #getDefaultAnnotations(Tree, AnnotatedTypeMirror)}.
   *
   * @param tree tree where the type is used
   * @param type type to determine the defaulted version for
   * @return the annotated type mirror with default annotations
   */
  public AnnotatedTypeMirror getDefaultAnnotationsForWarnRedundant(
      Tree tree, AnnotatedTypeMirror type) {
    AnnotatedTypeMirror copy = type.deepCopy();
    copy.removePrimaryAnnotations(type.getPrimaryAnnotations());
    addComputedTypeAnnotationsForWarnRedundant(tree, copy, false);
    return copy;
  }

  /**
   * Like {@link #addComputedTypeAnnotations(Tree, AnnotatedTypeMirror)}. Overriding implementations
   * typically simply pass the boolean to calls to super.
   *
   * @param tree an AST node
   * @param type the type obtained from tree
   * @param iUseFlow if true, use information from dataflow analysis
   */
  protected void addComputedTypeAnnotations(Tree tree, AnnotatedTypeMirror type, boolean iUseFlow) {
    if (root == null && ajavaTypes.isParsing()) {
      return;
    }
    assert root != null
        : "GenericAnnotatedTypeFactory.addComputedTypeAnnotations: "
            + " root needs to be set when used on trees; factory: "
            + this.getClass();

    String thisClass = null;
    String treeString = null;
    if (debug) {
      thisClass = this.getClass().getSimpleName();
      if (thisClass.endsWith("AnnotatedTypeFactory")) {
        thisClass = thisClass.substring(0, thisClass.length() - "AnnotatedTypeFactory".length());
      }
      treeString = TreeUtils.toStringTruncated(tree, 60);
    }
    log(
        "%s GATF.addComputedTypeAnnotations#1(%s, %s, %s)%n",
        thisClass, treeString, type, iUseFlow);
    if (!TreeUtils.isExpressionTree(tree)) {
      // Don't apply defaults to expressions. Their types may be computed from subexpressions
      // in treeAnnotator.
      addAnnotationsFromDefaultForType(TreeUtils.elementFromTree(tree), type);
      log("%s GATF.addComputedTypeAnnotations#2(%s, %s)%n", thisClass, treeString, type);
    }
    applyQualifierParameterDefaults(tree, type);
    log("%s GATF.addComputedTypeAnnotations#3(%s, %s)%n", thisClass, treeString, type);
    treeAnnotator.visit(tree, type);
    log(
        "%s GATF.addComputedTypeAnnotations#4(%s, %s)%n  treeAnnotator=%s%n",
        thisClass, treeString, type, treeAnnotator);
    if (TreeUtils.isExpressionTree(tree)) {
      // If a tree annotator did not add a type, add the DefaultForUse default.
      addAnnotationsFromDefaultForType(TreeUtils.elementFromTree(tree), type);
      log("%s GATF.addComputedTypeAnnotations#5(%s, %s)%n", thisClass, treeString, type);
    }
    typeAnnotator.visit(type, null);
    log(
        "%s GATF.addComputedTypeAnnotations#6(%s, %s)%n  typeAnnotator=%s%n",
        thisClass, treeString, type, typeAnnotator);
    defaults.annotate(tree, type);
    log("%s GATF.addComputedTypeAnnotations#7(%s, %s)%n", thisClass, treeString, type);

    if (iUseFlow) {
      Value inferred = getInferredValueFor(tree);
      if (inferred != null) {
        applyInferredAnnotations(type, inferred);
        log(
            "%s GATF.addComputedTypeAnnotations#8(%s, %s), inferred=%s%n",
            thisClass, treeString, type, inferred);
      }
    }
    log(
        "%s GATF.addComputedTypeAnnotations#9(%s, %s, %s) done%n",
        thisClass, treeString, type, iUseFlow);
  }

  /**
   * Like {@link #addComputedTypeAnnotations(Tree, AnnotatedTypeMirror, boolean)}.
   *
   * <p>For use ONLY by the {@code -AwarnRedundantAnnotations} command-line option. Might add fewer
   * annotations than {@link #addComputedTypeAnnotations(Tree, AnnotatedTypeMirror, boolean)}.
   *
   * @param tree an AST node
   * @param type the type obtained from tree
   * @param iUseFlow if true, use information from dataflow analysis
   */
  protected void addComputedTypeAnnotationsForWarnRedundant(
      Tree tree, AnnotatedTypeMirror type, boolean iUseFlow) {
    // Default implementation does nothing special.
    addComputedTypeAnnotations(tree, type, iUseFlow);
  }

  /**
   * Flow analysis will be performed if all of the following are true.
   *
   * <ul>
   *   <li>{@code classTree} is a {@link ClassTree}
   *   <li>Flow analysis has not already been performed on {@code classTree}
   * </ul>
   *
   * @param classTree the tree to check and possibly perform flow analysis on
   */
  protected void performFlowAnalysisForClassOnce(ClassTree classTree) {
    // For performance reasons, we require that getAnnotatedType is called
    // on the ClassTree before it's called on any code contained in the class,
    // so that we can perform flow analysis on the class.  Previously we
    // used TreePath.getPath to find enclosing classes, but that call
    // alone consumed more than 10% of execution time.  See
    // BaseTypeVisitor.visitClass for the call to getAnnotatedType that
    // triggers analysis.
    if (!scannedClasses.containsKey(classTree)) {
      performFlowAnalysisForClass(classTree);
    }
  }

  /**
   * Returns true if this type factory does not use dataflow analysis, or if dataflow analysis is
   * not running and has finished for the given class. Then, the types of the expressions in the
   * class no longer change.
   *
   * @param classTree a class
   * @return true if this type factory does not use dataflow analysis, or if dataflow analysis is
   *     not running and has finished for {@code classTree}
   */
  public boolean isFlowAnalysisFinished(ClassTree classTree) {
    if (!everUseFlow) {
      return true;
    }
    return !analysis.isRunning() && scannedClasses.get(classTree) == ScanState.FINISHED;
  }

  /**
   * Returns the inferred value (by the org.checkerframework.dataflow analysis) for a given tree.
   *
   * @param tree the tree
   * @return the value for the tree, if one has been computed by dataflow. If no value has been
   *     computed, null is returned (this does not mean that no value will ever be computed for the
   *     given tree).
   */
  public @Nullable Value getInferredValueFor(Tree tree) {
    if (tree == null) {
      throw new BugInCF("GenericAnnotatedTypeFactory.getInferredValueFor called with null tree");
    }
    if (!analysis.isRunning() && flowResult == null) {
      // When parsing stub or ajava files, the analysis is not running (it has not yet
      // started), and flowResult is null (no analysis has occurred). Instead of attempting to
      // find a non-existent inferred type, return null.
      return null;
    }
    Value as = null;
    if (analysis.isRunning()) {
      as = analysis.getValue(tree);
    }
    if (as == null) {
      as = flowResult.getValue(tree);
    }
    return as;
  }

  /**
   * Applies the annotations inferred by the org.checkerframework.dataflow analysis to the type
   * {@code type}.
   *
   * @param type the type to modify
   * @param inferred the inferred annotations to apply
   */
  protected void applyInferredAnnotations(AnnotatedTypeMirror type, Value inferred) {
    DefaultInferredTypesApplier applier =
        new DefaultInferredTypesApplier(getQualifierHierarchy(), this);
    applier.applyInferredType(type, inferred.getAnnotations(), inferred.getUnderlyingType());
  }

  /**
   * Applies defaults for types in a class with a qualifier parameter.
   *
   * <p>Within a class with {@code @HasQualifierParameter}, types with that class default to the
   * polymorphic qualifier rather than the typical default. Local variables with a type that has a
   * qualifier parameter are initialized to the type of their initializer, rather than the default
   * for local variables.
   *
   * @param tree a Tree whose type is {@code type}
   * @param type where the defaults are applied
   */
  protected void applyQualifierParameterDefaults(Tree tree, AnnotatedTypeMirror type) {
    applyQualifierParameterDefaults(TreeUtils.elementFromTree(tree), type);
  }

  /**
   * Applies defaults for types in a class with a qualifier parameter.
   *
   * <p>Within a class with {@code @HasQualifierParameter}, types with that class default to the
   * polymorphic qualifier rather than the typical default. Local variables with a type that has a
   * qualifier parameter are initialized to the type of their initializer, rather than the default
   * for local variables.
   *
   * @param elt an Element whose type is {@code type}
   * @param type where the defaults are applied
   */
  protected void applyQualifierParameterDefaults(@Nullable Element elt, AnnotatedTypeMirror type) {
    if (elt == null) {
      return;
    }
    switch (elt.getKind()) {
      case CONSTRUCTOR,
          METHOD,
          FIELD,
          RESOURCE_VARIABLE,
          EXCEPTION_PARAMETER,
          LOCAL_VARIABLE,
          BINDING_VARIABLE,
          PARAMETER -> {} // continue below
      default -> {
        return;
      }
    }

    applyLocalVariableQualifierParameterDefaults(elt, type);

    TypeElement enclosingClass = ElementUtils.enclosingTypeElement(elt);
    AnnotationMirrorSet tops;
    if (enclosingClass != null) {
      tops = getQualifierParameterHierarchies(enclosingClass);
    } else {
      return;
    }
    if (tops.isEmpty()) {
      return;
    }
    AnnotationMirrorSet polyWithQualParam = new AnnotationMirrorSet();
    for (AnnotationMirror top : tops) {
      AnnotationMirror poly = qualHierarchy.getPolymorphicAnnotation(top);
      if (poly != null) {
        polyWithQualParam.add(poly);
      }
    }
    new TypeAnnotator(this) {
      @Override
      public Void visitDeclared(AnnotatedDeclaredType type, Void aVoid) {
        if (type.getUnderlyingType().asElement().equals(enclosingClass)) {
          type.addMissingAnnotations(polyWithQualParam);
        }
        return super.visitDeclared(type, aVoid);
      }
    }.visit(type);
  }

  /**
   * Defaults local variables with types that have a qualifier parameter to the type of their
   * initializer, if an initializer is present. The initializer of the binding variable of a type
   * pattern that is not nested in a record pattern is the expression that the pattern is matched
   * against. Does nothing for other local variables with no initializer.
   *
   * @param elt an Element whose type is {@code type}
   * @param type where the defaults are applied
   */
  private void applyLocalVariableQualifierParameterDefaults(Element elt, AnnotatedTypeMirror type) {
    if (!ElementUtils.isLocalVariable(elt)
        || getQualifierParameterHierarchies(type).isEmpty()
        || variablesUnderInitialization.contains(elt)) {
      return;
    }

    Tree declTree = declarationFromElement(elt);
    if (!(declTree instanceof VariableTree declVt)) {
      return;
    }

    ExpressionTree initializer = declVt.getInitializer();
    if (initializer == null) {
      initializer = getTypePatternMatchedExpression(declVt);
    }
    if (initializer == null) {
      return;
    }

    VariableElement variableElt = (VariableElement) elt;
    variablesUnderInitialization.add(variableElt);
    AnnotatedTypeMirror initializerType;
    if (shouldCache && initializerCache.containsKey(initializer)) {
      initializerType = initializerCache.get(initializer);
    } else {
      // When this method is called by getAnnotatedTypeLhs, flow is turned off.
      // Turn it back on so the type of the initializer is the refined type.
      boolean oldUseFlow = useFlow;
      useFlow = everUseFlow;
      try {
        initializerType = getAnnotatedType(initializer);
      } finally {
        useFlow = oldUseFlow;
      }
    }

    AnnotationMirrorSet qualParamTypes = new AnnotationMirrorSet();
    for (AnnotationMirror initializerAnnotation : initializerType.getAnnotations()) {
      if (hasQualifierParameterInHierarchy(
          type, qualHierarchy.getTopAnnotation(initializerAnnotation))) {
        qualParamTypes.add(initializerAnnotation);
      }
    }

    type.addMissingAnnotations(qualParamTypes);
    variablesUnderInitialization.remove(variableElt);
    if (shouldCache) {
      initializerCache.put(initializer, initializerType);
    }
  }

  /**
   * If {@code varTree} is the binding variable of a type pattern in an instanceof or a case label,
   * returns the left operand of the instanceof or the selector expression of the switch. Otherwise,
   * returns null.
   *
   * @param varTree a variable declaration
   * @return the expression that the type pattern that declares {@code varTree} is matched against,
   *     or null
   */
  private @Nullable ExpressionTree getTypePatternMatchedExpression(VariableTree varTree) {
    TreePath path = getPath(varTree);
    if (path == null || !(path.getParentPath().getLeaf() instanceof BindingPatternTree)) {
      return null;
    }
    TreePath patternParent = path.getParentPath().getParentPath();
    if (patternParent.getLeaf() instanceof InstanceOfTree instanceOfTree) {
      return instanceOfTree.getExpression();
    }
    if (PatternCaseLabelUtils.isPatternCaseLabelTree(patternParent.getLeaf())) {
      // The parent of the case label is a case, whose parent is a switch.
      return TreeUtils.switchSelector(patternParent.getParentPath().getParentPath().getLeaf());
    }
    return null;
  }

  /**
   * To add annotations to the type of method or constructor parameters, add a {@link TypeAnnotator}
   * using {@link #createTypeAnnotator()} and see the comment in {@link
   * TypeAnnotator#visitExecutable(org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType,
   * Void)}.
   *
   * @param elt an element
   * @param type the type obtained from {@code elt}
   */
  @Override
  public void addComputedTypeAnnotations(Element elt, AnnotatedTypeMirror type) {
    addAnnotationsFromDefaultForType(elt, type);
    applyQualifierParameterDefaults(elt, type);
    typeAnnotator.visit(type, null);
    defaults.annotate(elt, type);
    dependentTypesHelper.atLocalVariable(type, elt);
  }

  @Override
  protected ParameterizedExecutableType methodFromUse(
      MethodInvocationTree tree, boolean inferTypeArg) {
    ParameterizedExecutableType mType = super.methodFromUse(tree, inferTypeArg);
    AnnotatedExecutableType method = mType.executableType();
    dependentTypesHelper.atMethodInvocation(method, tree);
    return mType;
  }

  @Override
  public void methodFromUsePreSubstitution(
      ExpressionTree tree, AnnotatedExecutableType type, boolean resolvePolyQuals) {
    super.methodFromUsePreSubstitution(tree, type, resolvePolyQuals);
    if (tree instanceof MethodInvocationTree mit && resolvePolyQuals) {
      poly.resolve(mit, type);
    }
  }

  @Override
  protected void resolvePolymorphicQualifiersWithReceiver(
      AnnotatedTypeMirror receiverType, AnnotatedExecutableType type) {
    super.resolvePolymorphicQualifiersWithReceiver(receiverType, type);
    poly.resolveWithReceiver(receiverType, type);
  }

  @Override
  public List<AnnotatedTypeParameterBounds> typeVariablesFromUse(
      AnnotatedDeclaredType type, TypeElement element) {
    List<AnnotatedTypeParameterBounds> f = super.typeVariablesFromUse(type, element);
    dependentTypesHelper.atParameterizedTypeUse(f, element);
    return f;
  }

  /**
   * Returns the empty store.
   *
   * @return the empty store
   */
  public Store getEmptyStore() {
    return emptyStore;
  }

  /**
   * Returns the type factory used by a subchecker. Throws an exception if no matching subchecker
   * was found or if the type factory is null. The caller must know the exact checker class to
   * request.
   *
   * <p>Because the visitor path is copied, call this method each time a subfactory is needed rather
   * than store the returned subfactory in a field.
   *
   * @param subCheckerClass the exact class of the subchecker
   * @param <T> the type of {@code subCheckerClass}'s {@link AnnotatedTypeFactory}
   * @return the AnnotatedTypeFactory of the subchecker; never null
   * @see #getTypeFactoryOfSubcheckerOrNull
   */
  @SuppressWarnings("TypeParameterUnusedInFormals") // Intentional abuse
  public final <T extends GenericAnnotatedTypeFactory<?, ?, ?, ?>> T getTypeFactoryOfSubchecker(
      Class<? extends SourceChecker> subCheckerClass) {
    T result = getTypeFactoryOfSubcheckerOrNull(subCheckerClass);
    if (result == null) {
      throw new TypeSystemError(
          "In "
              + this.getClass().getSimpleName()
              + ", no type factory found for "
              + subCheckerClass.getSimpleName()
              + ".");
    }
    return result;
  }

  /**
   * Returns the type factory used by a subchecker. Returns null if no matching subchecker was found
   * or if the type factory is null. The caller must know the exact checker class to request.
   *
   * <p>Because the visitor path is copied, call this method each time a subfactory is needed rather
   * than store the returned subfactory in a field.
   *
   * @param subCheckerClass the exact class of the subchecker
   * @param <T> the type of {@code subCheckerClass}'s {@link AnnotatedTypeFactory}
   * @return the AnnotatedTypeFactory of the subchecker or null if no subchecker exists
   * @see #getTypeFactoryOfSubchecker
   */
  @SuppressWarnings("TypeParameterUnusedInFormals") // Intentional abuse
  public <T extends GenericAnnotatedTypeFactory<?, ?, ?, ?>>
      @Nullable T getTypeFactoryOfSubcheckerOrNull(Class<? extends SourceChecker> subCheckerClass) {
    SourceChecker subSouceChecker = checker.getSubchecker(subCheckerClass);
    if (subSouceChecker == null || !(subSouceChecker instanceof BaseTypeChecker subchecker)) {
      return null;
    }

    @SuppressWarnings(
        "unchecked" // This might not be safe, but the caller of the method should use the
    // correct type.
    )
    T subFactory = (T) subchecker.getTypeFactory();
    if (subFactory != null) {
      subFactory.setVisitorTreePath(getVisitorTreePath());
    }
    return subFactory;
  }

  /**
   * Returns true if the local variable default annotation should be applied to type variables.
   *
   * <p>It is initialized to true if data flow is used by the checker. It is set to false when
   * getting the assignment context for type argument inference.
   *
   * @see GenericAnnotatedTypeFactory#getAnnotatedTypeLhsNoTypeVarDefault
   * @return shouldDefaultTypeVarLocals
   */
  public boolean getShouldDefaultTypeVarLocals() {
    return shouldDefaultTypeVarLocals;
  }

  /** The CFGVisualizer to be used by all CFAbstractAnalysis instances. */
  protected final CFGVisualizer<Value, Store, TransferFunction> cfgVisualizer;

  /**
   * Creates a new CFGVisualizer.
   *
   * @return a new CFGVisualizer, or null if none will be used on this run
   */
  protected @Nullable CFGVisualizer<Value, Store, TransferFunction> createCFGVisualizer() {
    if (checker.hasOption("flowdotdir")) {
      String flowdotdir = checker.getOption("flowdotdir");
      if (flowdotdir.equals("")) {
        throw new UserError("Empty string provided for -Aflowdotdir command-line argument");
      }
      boolean verbose = checker.hasOption("verbosecfg");

      Map<String, Object> args = new HashMap<>(4);
      args.put("outdir", flowdotdir);
      args.put("verbose", verbose);
      args.put("checkerName", getCheckerName());

      CFGVisualizer<Value, Store, TransferFunction> res = new DOTCFGVisualizer<>();
      res.init(args);
      return res;
    } else if (checker.hasOption("cfgviz")) {
      List<String> opts = checker.getStringsOption("cfgviz", ',');
      if (opts.isEmpty()) {
        throw new UserError(
            "-Acfgviz specified without arguments, should be -Acfgviz=VizClassName[,opts,...]");
      }
      String vizClassName = opts.get(0);
      if (!Signatures.isBinaryName(vizClassName)) {
        throw new UserError(
            "Bad -Acfgviz class name \"%s\", should be a binary name.", vizClassName);
      }

      Map<String, Object> args = processCFGVisualizerOption(opts);
      if (!args.containsKey("verbose")) {
        boolean verbose = checker.hasOption("verbosecfg");
        args.put("verbose", verbose);
      }
      args.put("checkerName", getCheckerName());

      CFGVisualizer<Value, Store, TransferFunction> res =
          BaseTypeChecker.invokeConstructorFor(vizClassName, null, null);
      if (res == null) {
        throw new UserError("Can't load " + vizClassName);
      }
      res.init(args);
      return res;
    }
    // Nobody expected to use cfgVisualizer if neither option given.
    return null;
  }

  /** A simple utility method to determine a short checker name to be used by CFG visualizations. */
  private String getCheckerName() {
    String checkerName = checker.getClass().getSimpleName();
    if (checkerName.endsWith("Checker")) {
      checkerName = checkerName.substring(0, checkerName.length() - "Checker".length());
    } else if (checkerName.endsWith("Subchecker")) {
      checkerName = checkerName.substring(0, checkerName.length() - "Subchecker".length());
    }
    return checkerName;
  }

  /**
   * Parses keys or key-value pairs into a map from key to value (to true if no value is provided).
   *
   * @param opts the CFG visualization options
   * @return a map that represents the options
   */
  private Map<String, Object> processCFGVisualizerOption(List<String> opts) {
    Map<String, Object> res = new HashMap<>(MapsP.mapCapacity(opts.size() - 1));
    // Index 0 is the visualizer class name and can be ignored.
    for (int i = 1; i < opts.size(); ++i) {
      String opt = opts.get(i);
      String[] split = opt.split("=", -1);
      switch (split.length) {
        case 1 -> res.put(split[0], true);
        case 2 -> res.put(split[0], split[1]);
        default -> throw new UserError("Too many '=' in cfgviz option: " + opt);
      }
    }
    return res;
  }

  /**
   * Returns the CFGVisualizer to be used by all CFAbstractAnalysis instances.
   *
   * @return the CFGVisualizer
   */
  public CFGVisualizer<Value, Store, TransferFunction> getCFGVisualizer() {
    return cfgVisualizer;
  }

  @Override
  public void postAsMemberOf(AnnotatedTypeMirror type, AnnotatedTypeMirror owner, Element element) {
    super.postAsMemberOf(type, owner, element);
    if (element.getKind() == ElementKind.FIELD) {
      poly.resolve(((VariableElement) element), owner, type);
    }
  }

  /**
   * Adds default qualifiers based on the underlying type of {@code type} to {@code type}. If {@code
   * element} is a local variable, or if the type already has an annotation from the relevant type
   * hierarchy, then the defaults are not added.
   *
   * <p>(This uses both the {@link DefaultQualifierForUseTypeAnnotator} and {@link
   * DefaultForTypeAnnotator}.)
   *
   * @param element possibly null element whose type is {@code type}
   * @param type the type to which defaults are added
   */
  protected void addAnnotationsFromDefaultForType(
      @Nullable Element element, AnnotatedTypeMirror type) {
    if (element != null && ElementUtils.isLocalVariable(element)) {
      // It's a local variable.
      if (type.getKind() == TypeKind.DECLARED) {
        // If this is a type for a local variable, don't apply the default to the primary
        // location.
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        if (declaredType.getEnclosingType() != null) {
          defaultQualifierForUseTypeAnnotator.visit(declaredType.getEnclosingType());
          defaultForTypeAnnotator.visit(declaredType.getEnclosingType());
        }
        for (AnnotatedTypeMirror typeArg : declaredType.getTypeArguments()) {
          defaultQualifierForUseTypeAnnotator.visit(typeArg);
          defaultForTypeAnnotator.visit(typeArg);
        }
      } else if (type.getKind() == TypeKind.UNION) {
        // The type of a multi-catch exception parameter.  As for a parameter whose type is a single
        // declared type, don't apply the default to the primary location of any alternative.
        for (AnnotatedDeclaredType alternative : ((AnnotatedUnionType) type).getAlternatives()) {
          addAnnotationsFromDefaultForType(element, alternative);
        }
      } else if (type.getKind().isPrimitive()) {
        // Don't apply the default for local variables with primitive types. (The primary
        // location is the only location, so this is a special case of the above.)
      } else {
        defaultQualifierForUseTypeAnnotator.visit(type);
        defaultForTypeAnnotator.visit(type);
      }
    } else {
      // It's not a local variable.
      defaultQualifierForUseTypeAnnotator.visit(type);
      defaultForTypeAnnotator.visit(type);
    }
  }

  /**
   * Outputs a message, if logging is on.
   *
   * @param format a format string
   * @param args arguments to the format string
   */
  @FormatMethod
  private static void log(String format, Object... args) {
    if (debug) {
      System.out.flush();
      SystemP.sleep(1); // logging can interleave with typechecker output
      System.out.printf(format, args);
    }
  }

  /** For each type, whether it is relevant. A cache to avoid repeated re-computation. */
  private final Map<TypeMirror, Boolean> isRelevantCache = MapsP.createLruCache(300);

  /**
   * Returns true if users can write type annotations from this type system directly on the given
   * Java type.
   *
   * <p>For a compound type, returns true only if a programmer can write a type qualifier on the top
   * level of the compound type. That is, this method might return false even when it is possible to
   * write type qualifiers on elements of the type.
   *
   * <p>Subclasses should override {@code #isRelevantImpl} instead of this method.
   *
   * @param tm a type
   * @return true if users can write type annotations from this type system directly on the given
   *     Java type
   */
  public final boolean isRelevant(TypeMirror tm) {
    if (relevantJavaTypes == null) {
      return true;
    }
    if (tm.getKind() != TypeKind.PACKAGE && tm.getKind() != TypeKind.MODULE) {
      tm = types.erasure(tm);
    }
    Boolean cachedResult = isRelevantCache.get(tm);
    if (cachedResult != null) {
      return cachedResult;
    }
    boolean result = isRelevantImpl(tm);
    isRelevantCache.put(tm, result);
    return result;
  }

  /**
   * Returns true if users can write type annotations from this type system directly on the given
   * Java type.
   *
   * <p>For a compound type, returns true only if a programmer can write a type qualifier on the top
   * level of the compound type. That is, this method might return false even when it is possible to
   * write type qualifiers on elements of the type.
   *
   * <p>Subclasses should override {@code #isRelevantImpl} instead of this method.
   *
   * @param tm a type
   * @return true if users can write type annotations from this type system directly on the given
   *     Java type
   */
  public final boolean isRelevant(AnnotatedTypeMirror tm) {
    return isRelevant(tm.getUnderlyingType());
  }

  /**
   * Returns true if users can write type annotations from this type system on the given Java type.
   * Does not use a cache.
   *
   * <p>Clients should never call this. Call {@link #isRelevant} instead. This is a helper method
   * for {@link #isRelevant}.
   *
   * <p>An override must handle every type, including the types for which this implementation
   * returns true immediately: those in {@link #relevantJavaTypes}, and every type if {@code
   * relevantJavaTypes == null}. An override can call {@code super} to do so.
   *
   * @param tm a type
   * @return true if users can write type annotations from this type system on the given Java type
   */
  protected boolean isRelevantImpl(TypeMirror tm) {

    if (relevantJavaTypes == null) {
      return true;
    }

    if (relevantJavaTypes.contains(tm)) {
      return true;
    }

    switch (tm.getKind()) {

      // Primitives have no subtyping relationships, but the lookup might have failed
      // because tm has metadata such as annotations.
      case BOOLEAN, BYTE, CHAR, DOUBLE, FLOAT, INT, LONG, SHORT -> {
        for (TypeMirror relevantJavaType : relevantJavaTypes) {
          if (types.isSameType(tm, relevantJavaType)) {
            return true;
          }
        }
        return false;
      }

      // Void is never relevant
      case VOID -> {
        return false;
      }

      case ARRAY -> {
        return arrayTypesAreRelevant;
      }

      case DECLARED -> {
        for (TypeMirror relevantJavaType : relevantJavaTypes) {
          if (types.isSubtype(relevantJavaType, tm) || types.isSubtype(tm, relevantJavaType)) {
            return true;
          }
        }
        return false;
      }

      case TYPEVAR -> {
        return isRelevant(((TypeVariable) tm).getUpperBound());
      }

      case NULL -> {
        for (TypeMirror relevantJavaType : relevantJavaTypes) {
          switch (relevantJavaType.getKind()) {
            case BOOLEAN:
            case BYTE:
            case CHAR:
            case DOUBLE:
            case FLOAT:
            case INT:
            case LONG:
            case SHORT:
              continue;

            case ERROR:
            case NONE:
            case VOID:
              continue;

            case MODULE:
            case PACKAGE:
              continue;

            case NULL:
            default:
              return true;
          }
        }
        return false;
      }

      case EXECUTABLE, MODULE, PACKAGE -> {
        return false;
      }

      default -> throw new BugInCF("isRelevantImpl(%s): Unexpected TypeKind %s", tm, tm.getKind());
    }
  }

  /**
   * Returns true if users can write type annotations from this type system on array types.
   *
   * @return true if users can write type annotations from this type system on array types
   */
  public final boolean arrayTypesAreRelevant() {
    return arrayTypesAreRelevant;
  }

  /** The cached message about relevant types. */
  private @MonotonicNonNull String irrelevantExtraMessage = null;

  /**
   * Returns a string that can be passed to the "anno.on.irrelevant" error, giving information about
   * which types are relevant.
   *
   * @return a string that can be passed to the "anno.on.irrelevant" error, possibly the empty
   *     string
   */
  public String irrelevantExtraMessage() {
    if (irrelevantExtraMessage == null) {
      if (relevantJavaTypes == null) {
        irrelevantExtraMessage = "";
      } else {
        irrelevantExtraMessage = "; only applicable to " + relevantJavaTypes;
        if (arrayTypesAreRelevant) {
          irrelevantExtraMessage += " and arrays";
        }
      }
    }
    return irrelevantExtraMessage;
  }

  /**
   * Returns the type of the default value of the given type. The default value is 0, false, or
   * null.
   *
   * @param typeMirror a type
   * @return the annotated type of {@code typeMirror}'s default value
   */
  // TODO: Cache results to avoid recomputation.
  public AnnotatedTypeMirror getDefaultValueAnnotatedType(TypeMirror typeMirror) {
    Tree defaultValueTree = TreeUtils.getDefaultValueTree(typeMirror, processingEnv);
    TypeMirror defaultValueTM = TreeUtils.typeOf(defaultValueTree);
    AnnotatedTypeMirror defaultValueATM =
        AnnotatedTypeMirror.createType(defaultValueTM, this, false);
    addComputedTypeAnnotations(defaultValueTree, defaultValueATM, false);
    return defaultValueATM;
  }

  /**
   * Returns the contract annotations (that is, pre- and post-conditions) for the given AMethod.
   * Does not modify the AMethod.
   *
   * <p>This overload must only be called when using WholeProgramInferenceScenes.
   *
   * @param m the AFU representation of a method
   * @return the contract annotations for the method
   */
  public List<AnnotationMirror> getContractAnnotations(AMethod m) {
    List<AnnotationMirror> preconds = getPreconditionAnnotations(m);
    List<AnnotationMirror> postconds = getPostconditionAnnotations(m, preconds);

    List<AnnotationMirror> result = preconds;
    result.addAll(postconds);
    return result;
  }

  /**
   * Returns the precondition annotations for the given AMethod. Does not modify the AMethod.
   *
   * <p>This overload must only be called when using WholeProgramInferenceScenes.
   *
   * @param m the AFU representation of a method
   * @return the precondition annotations for the method
   */
  public List<AnnotationMirror> getPreconditionAnnotations(AMethod m) {
    int size = m.getPreconditions().size();
    List<AnnotationMirror> result = new ArrayList<>(size);
    if (size == 0) {
      return result;
    }

    WholeProgramInferenceImplementation<?> wholeProgramInference =
        (WholeProgramInferenceImplementation<?>) getWholeProgramInference();
    WholeProgramInferenceScenesStorage storage =
        (WholeProgramInferenceScenesStorage) wholeProgramInference.getStorage();

    for (Map.Entry<String, AField> entry : m.getPreconditions().entrySet()) {
      TypeMirror typeMirror = entry.getValue().getTypeMirror();
      if (typeMirror == null) {
        throw new BugInCF(
            "null TypeMirror in AField inferred by WPI precondition inference. AField: "
                + entry.getValue().toString());
      }

      AnnotatedTypeMirror declaredType = storage.getPreconditionDeclaredType(m, entry.getKey());
      AnnotatedTypeMirror inferredType =
          storage.atmFromStorageLocation(typeMirror, entry.getValue().type);
      result.addAll(getPreconditionAnnotations(entry.getKey(), inferredType, declaredType));
    }
    result.sort(Ordering.usingToString());
    return result;
  }

  /**
   * Returns the postcondition annotations for the given AMethod. Does not modify the AMethod.
   *
   * <p>This overload must only be called when using WholeProgramInferenceScenes.
   *
   * @param m the AFU representation of a method
   * @param preconds the precondition annotations for the method; used to suppress redundant
   *     postconditions
   * @return the postcondition annotations for the method
   */
  public List<AnnotationMirror> getPostconditionAnnotations(
      AMethod m, List<AnnotationMirror> preconds) {
    int size = m.getPostconditions().size();
    List<AnnotationMirror> result = new ArrayList<>(size);
    if (size == 0) {
      return result;
    }

    WholeProgramInferenceImplementation<?> wholeProgramInference =
        (WholeProgramInferenceImplementation<?>) getWholeProgramInference();
    WholeProgramInferenceScenesStorage storage =
        (WholeProgramInferenceScenesStorage) wholeProgramInference.getStorage();

    for (Map.Entry<String, AField> entry : m.getPostconditions().entrySet()) {
      TypeMirror typeMirror = entry.getValue().getTypeMirror();
      if (typeMirror == null) {
        throw new BugInCF(
            "null TypeMirror in AField inferred by WPI postcondition inference. AField: "
                + entry.getValue().toString());
      }

      AnnotatedTypeMirror declaredType = storage.getPostconditionDeclaredType(m, entry.getKey());
      AnnotatedTypeMirror inferredType =
          storage.atmFromStorageLocation(typeMirror, entry.getValue().type);
      result.addAll(
          getPostconditionAnnotations(entry.getKey(), inferredType, declaredType, preconds));
    }
    result.sort(Ordering.usingToString());
    return result;
  }

  /**
   * Returns the contract annotations (that is, pre- and post-conditions) for the given
   * CallableDeclarationAnnos. Does not modify the CallableDeclarationAnnos.
   *
   * <p>This overload must only be called when using WholeProgramInferenceJavaParserStorage.
   *
   * @param methodAnnos annotation data for a method
   * @return contract annotations for the method
   */
  public List<AnnotationMirror> getContractAnnotations(
      WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos methodAnnos) {
    List<AnnotationMirror> preconds = getPreconditionAnnotations(methodAnnos);
    List<AnnotationMirror> postconds = getPostconditionAnnotations(methodAnnos, preconds);

    List<AnnotationMirror> result = preconds;
    result.addAll(postconds);
    return result;
  }

  /**
   * Returns the precondition annotations for the given CallableDeclarationAnnos. Does not modify
   * the CallableDeclarationAnnos.
   *
   * <p>This overload must only be called when using WholeProgramInferenceJavaParserStorage.
   *
   * @param methodAnnos annotation data for a method
   * @return precondition annotations for the method
   */
  public List<AnnotationMirror> getPreconditionAnnotations(
      WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos methodAnnos) {
    List<AnnotationMirror> result = new ArrayList<>();
    for (Map.Entry<String, InferredDeclared> entry : methodAnnos.getPreconditions().entrySet()) {
      result.addAll(
          getPreconditionAnnotations(
              entry.getKey(), entry.getValue().inferred(), entry.getValue().declared()));
    }
    result.sort(Ordering.usingToString());
    return result;
  }

  /**
   * Returns the postcondition annotations for the given CallableDeclarationAnnos. Does not modify
   * the CallableDeclarationAnnos.
   *
   * <p>This overload must only be called when using WholeProgramInferenceJavaParserStorage.
   *
   * @param methodAnnos annotation data for a method
   * @param preconds the precondition annotations for the method; used to suppress redundant
   *     postconditions
   * @return postcondition annotations for the method
   */
  public List<AnnotationMirror> getPostconditionAnnotations(
      WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos methodAnnos,
      List<AnnotationMirror> preconds) {
    List<AnnotationMirror> result = new ArrayList<>();
    for (Map.Entry<String, InferredDeclared> entry : methodAnnos.getPostconditions().entrySet()) {
      result.addAll(
          getPostconditionAnnotations(
              entry.getKey(), entry.getValue().inferred(), entry.getValue().declared(), preconds));
    }
    result.sort(Ordering.usingToString());
    return result;
  }

  /**
   * Returns a list of inferred {@code @RequiresQualifier} annotations for the given expression. By
   * default this list does not include any qualifier that has elements/arguments, which
   * {@code @RequiresQualifier} does not support. Subclasses can remove this restriction by
   * overriding {@link #createRequiresOrEnsuresQualifier}.
   *
   * <p>Each annotation in the list is of the form
   * {@code @RequiresQualifier(expression="expression", qualifier=MyQual.class)}. {@code expression}
   * must be a valid Java Expression string, in the same format used by {@link RequiresQualifier}.
   *
   * @param expression an expression
   * @param inferredType the type of the expression, on method entry
   * @param declaredType the declared type of the expression
   * @return precondition annotations for the element (possibly an empty list)
   */
  public final List<AnnotationMirror> getPreconditionAnnotations(
      String expression, AnnotatedTypeMirror inferredType, AnnotatedTypeMirror declaredType) {
    return getPreOrPostconditionAnnotations(
        expression, inferredType, declaredType, BeforeOrAfter.BEFORE, null);
  }

  /**
   * Returns a list of inferred {@code @EnsuresQualifier} annotations for the given expression. By
   * default this list does not include any qualifier that has elements/arguments, which
   * {@code @EnsuresQualifier} does not support; and, preconditions are not used to suppress
   * redundant postconditions. Subclasses can remove these restrictions by overriding {@link
   * #createRequiresOrEnsuresQualifier}.
   *
   * <p>Each annotation in the list is of the form {@code @EnsuresQualifier(expression="expression",
   * qualifier=MyQual.class)}. {@code expression} must be a valid Java Expression string, in the
   * same format used by {@link EnsuresQualifier}.
   *
   * @param expression an expression
   * @param inferredType the type of the expression, on method exit
   * @param declaredType the declared type of the expression
   * @param preconds the precondition annotations for the method; used to suppress redundant
   *     postconditions
   * @return postcondition annotations for the element (possibly an empty list)
   */
  public final List<AnnotationMirror> getPostconditionAnnotations(
      String expression,
      AnnotatedTypeMirror inferredType,
      AnnotatedTypeMirror declaredType,
      List<AnnotationMirror> preconds) {
    return getPreOrPostconditionAnnotations(
        expression, inferredType, declaredType, BeforeOrAfter.AFTER, preconds);
  }

  /**
   * Creates pre- and postcondition annotations. Helper method for {@link
   * #getPreconditionAnnotations} and {@link #getPostconditionAnnotations}.
   *
   * <p>Returns a {@code @RequiresQualifier} or {@code @EnsuresQualifier} annotation for the given
   * expression. Returns an empty list if none can be created, because the qualifier has
   * elements/arguments, which {@code @RequiresQualifier} and {@code @EnsuresQualifier} do not
   * support.
   *
   * <p>This implementation makes no assumptions about preconditions suppressing postconditions, but
   * subclasses can do so.
   *
   * @param expression an expression whose type annotations to return
   * @param inferredType the type of the expression, on method entry or exit (depending on the value
   *     of {@code preOrPost})
   * @param declaredType the declared type of the expression, which is used to determine if the
   *     inferred type supplies no additional information beyond the declared type
   * @param preOrPost what to return: preconditions or postconditions
   * @param preconds the precondition annotations for the method; used to suppress redundant
   *     postconditions; non-null exactly when {@code preOrPost} is {@code AFTER}
   * @return precondition or postcondition annotations for the element (possibly an empty list)
   */
  protected List<AnnotationMirror> getPreOrPostconditionAnnotations(
      String expression,
      AnnotatedTypeMirror inferredType,
      AnnotatedTypeMirror declaredType,
      Analysis.BeforeOrAfter preOrPost,
      @Nullable List<AnnotationMirror> preconds) {
    assert (preOrPost == BeforeOrAfter.BEFORE) == (preconds == null);

    if (getWholeProgramInference() == null) {
      return Collections.emptyList();
    }

    // TODO: should this only check the top-level annotations?
    if (declaredType.equals(inferredType)) {
      return Collections.emptyList();
    }

    List<AnnotationMirror> result = new ArrayList<>();
    for (AnnotationMirror inferredAm : inferredType.getPrimaryAnnotations()) {
      AnnotationMirror declaredAm = declaredType.getPrimaryAnnotationInHierarchy(inferredAm);
      if (declaredAm == null || AnnotationUtils.areSame(inferredAm, declaredAm)) {
        continue;
      }
      AnnotationMirror anno =
          createRequiresOrEnsuresQualifier(
              expression, inferredAm, declaredType, preOrPost, preconds);
      if (anno != null) {
        result.add(anno);
      }
    }
    return result;
  }

  /**
   * Matches parameter expressions as they appear in {@link EnsuresQualifier} and {@link
   * RequiresQualifier} annotations, e.g., "#1", "#2", etc.
   */
  protected static final Pattern formalParameterPattern = Pattern.compile("^#[0-9]+$");

  /**
   * Creates a {@code RequiresQualifier("...")} or {@code EnsuresQualifier("...")} annotation for
   * the given expression.
   *
   * <p>This is of the form {@code @RequiresQualifier(expression="expression",
   * qualifier=MyQual.class)} or {@code @EnsuresQualifier(expression="expression",
   * qualifier=MyQual.class)}, where "expression" is exactly the string {@code expression} and
   * MyQual is the annotation represented by {@code qualifier}.
   *
   * <p>Returns null if the expression is invalid when combined with the kind of annotation: for
   * example, precondition annotations on "this" and parameters ("#1", etc.) are not supported,
   * because receiver/parameter annotations should be inferred instead.
   *
   * <p>This implementation returns null if no annotation can be created, because the qualifier has
   * elements/arguments, which {@code @RequiresQualifier} and {@code @EnsuresQualifier} do not
   * support. Subclasses can override this method to return qualifiers that do have arguments
   * instead of returning null.
   *
   * @param expression the expression to which the qualifier applies
   * @param qualifier the qualifier that must be present
   * @param declaredType the declared type of the expression, which is used to avoid inferring
   *     redundant pre- or postcondition annotations
   * @param preOrPost what to return: a precondition or postcondition annotation
   * @param preconds the list of precondition annotations; used to suppress redundant
   *     postconditions; non-null exactly when {@code preOrPost} is {@code BeforeOrAfter.BEFORE}
   * @return a {@code RequiresQualifier("...")} or {@code EnsuresQualifier("...")} annotation for
   *     the given expression, or null
   */
  protected @Nullable AnnotationMirror createRequiresOrEnsuresQualifier(
      String expression,
      AnnotationMirror qualifier,
      AnnotatedTypeMirror declaredType,
      Analysis.BeforeOrAfter preOrPost,
      @Nullable List<AnnotationMirror> preconds) {

    // Do not generate RequiresQualifier annotations for "this" or parameter expressions.
    if (preOrPost == BeforeOrAfter.BEFORE
        && ("this".equals(expression) || formalParameterPattern.matcher(expression).matches())) {
      return null;
    }

    if (!qualifier.getElementValues().isEmpty()) {
      // @RequiresQualifier and @EnsuresQualifier do not yet support annotations with
      // elements/arguments.
      return null;
    }

    AnnotationBuilder builder =
        new AnnotationBuilder(
            processingEnv,
            preOrPost == BeforeOrAfter.BEFORE ? RequiresQualifier.class : EnsuresQualifier.class);
    builder.setValue("expression", new String[] {expression});
    builder.setValue("qualifier", AnnotationUtils.annotationMirrorToClass(qualifier));
    return builder.build();
  }

  /**
   * Adds a new entry to the shared CFG. If this is a subchecker, this method delegates to the
   * superchecker's GenericAnnotatedTypeFactory, if it exists. Duplicate keys must map to the same
   * CFG.
   *
   * <p>Calls to this method should be guarded by checking {@link #hasOrIsSubchecker}; it is
   * nonsensical to have a shared CFG when a checker is running alone.
   *
   * @param tree the source code corresponding to cfg
   * @param cfg the control flow graph to use for tree
   * @return true if a shared CFG was found to actually add to (duplicate keys also return true)
   */
  public boolean addSharedCFGForTree(Tree tree, ControlFlowGraph cfg) {
    if (!shouldCache) {
      return false;
    }
    BaseTypeChecker parentChecker = this.checker.getUltimateParentChecker();
    @SuppressWarnings("interning") // Checking reference equality.
    boolean parentIsThisChecker = parentChecker == this.checker;
    if (parentIsThisChecker) {
      // This is the ultimate parent.
      if (this.subcheckerSharedCFG == null) {
        this.subcheckerSharedCFG = new HashMap<>(getCacheSize());
      }
      if (!this.subcheckerSharedCFG.containsKey(tree)) {
        this.subcheckerSharedCFG.put(tree, cfg);
      } else {
        assert this.subcheckerSharedCFG.get(tree).equals(cfg);
      }
      return true;
    }

    // This is a subchecker.
    if (parentChecker != null) {
      GenericAnnotatedTypeFactory<?, ?, ?, ?> parentAtf = parentChecker.getTypeFactory();
      return parentAtf.addSharedCFGForTree(tree, cfg);
    } else {
      return false;
    }
  }

  /**
   * {@inheritDoc}
   *
   * <p>Because a group of subcheckers shares control flow graphs, and therefore the artificial
   * trees in them, this returns the ultimate parent checker's map: the one whose CFG builder
   * created the artificial trees, and the one that {@link #clearSharedCFG} clears.
   */
  @Override
  protected Map<Tree, Element> artificialTreeMap() {
    if (!hasOrIsSubchecker) {
      return super.artificialTreeMap();
    }
    BaseTypeChecker ultimateParent = this.checker.getUltimateParentChecker();
    @SuppressWarnings("interning") // Checking reference equality.
    boolean parentIsThisChecker = ultimateParent == this.checker;
    if (parentIsThisChecker) {
      return super.artificialTreeMap();
    }
    return ultimateParent.getTypeFactory().artificialTreeMap();
  }

  /**
   * Returns the shared control flow graph used for {@code tree} by this checker's topmost
   * superchecker. Returns null if no information is available about the given tree, or if this
   * checker has a parent checker that does not have a GenericAnnotatedTypeFactory.
   *
   * <p>Calls to this method should be guarded by checking {@link #hasOrIsSubchecker}; it is
   * nonsensical to have a shared CFG when a checker is running alone.
   *
   * @param tree the tree whose CFG should be looked up
   * @return the CFG stored by this checker's uppermost superchecker for tree, or null if it is not
   *     available
   */
  public @Nullable ControlFlowGraph getSharedCFGForTree(Tree tree) {
    if (!shouldCache) {
      return null;
    }
    BaseTypeChecker parentChecker = this.checker.getUltimateParentChecker();
    @SuppressWarnings("interning") // Checking reference equality.
    boolean parentIsThisChecker = parentChecker == this.checker;
    if (parentIsThisChecker) {
      // This is the ultimate parent;
      return this.subcheckerSharedCFG == null
          ? null
          : this.subcheckerSharedCFG.getOrDefault(tree, null);
    }

    // This is a subchecker.
    if (parentChecker != null) {
      GenericAnnotatedTypeFactory<?, ?, ?, ?> parentAtf = parentChecker.getTypeFactory();
      return parentAtf.getSharedCFGForTree(tree);
    } else {
      return null;
    }
  }

  /**
   * If kind = CONDITIONALPOSTCONDITION, returns the result element, e.g., {@link
   * EnsuresQualifierIf#result}. Otherwise, returns null.
   *
   * @param kind the kind of {@code contractAnnotation}
   * @param contractAnnotation a {@link RequiresQualifier}, {@link EnsuresQualifier}, or {@link
   *     EnsuresQualifierIf}
   * @return the {@code result} element of {@code contractAnnotation}, or null if it doesn't have a
   *     {@code result} element
   */
  public @Nullable Boolean getEnsuresQualifierIfResult(
      Contract.Kind kind, AnnotationMirror contractAnnotation) {
    if (kind == Contract.Kind.CONDITIONALPOSTCONDITION) {
      if (contractAnnotation instanceof EnsuresQualifierIf) {
        // It's the framework annotation @EnsuresQualifierIf
        return AnnotationUtils.getElementValueBoolean(
            contractAnnotation, ensuresQualifierIfResultElement, /*default is irrelevant*/ false);
      } else {
        // It's a checker-specific annotation such as @EnsuresMinLenIf
        @SuppressWarnings("deprecation") // concrete annotation class is not known
        Boolean result =
            AnnotationUtils.getElementValue(contractAnnotation, "result", Boolean.class, false);
        return result;
      }
    } else {
      return null;
    }
  }

  /**
   * If {@code contractAnnotation} is a framework annotation, returns its {@code expression}
   * element. Otherwise, {@code contractAnnotation} is defined in a checker. If kind =
   * CONDITIONALPOSTCONDITION, returns its {@code expression} element, else returns its {@code
   * value} element.
   *
   * @param kind the kind of {@code contractAnnotation}
   * @param contractAnnotation a {@link RequiresQualifier}, {@link EnsuresQualifier}, or {@link
   *     EnsuresQualifierIf}
   * @return the {@code expression} or {@code value} element of {@code contractAnnotation}, or null
   *     if it doesn't have one
   */
  public @Nullable List<String> getContractExpressions(
      Contract.Kind kind, AnnotationMirror contractAnnotation) {
    // First, handle framework annotations.
    if (contractAnnotation instanceof RequiresQualifier) {
      return AnnotationUtils.getElementValueArray(
          contractAnnotation, requiresQualifierExpressionElement, String.class);
    } else if (contractAnnotation instanceof EnsuresQualifier) {
      return AnnotationUtils.getElementValueArray(
          contractAnnotation, ensuresQualifierExpressionElement, String.class);
    } else if (contractAnnotation instanceof EnsuresQualifierIf) {
      return AnnotationUtils.getElementValueArray(
          contractAnnotation, ensuresQualifierIfExpressionElement, String.class);
    }
    // `contractAnnotation` is defined in a checker.
    String elementName = kind == Contract.Kind.CONDITIONALPOSTCONDITION ? "expression" : "value";
    @SuppressWarnings("deprecation") // concrete annotation class is not known
    List<String> result =
        AnnotationUtils.getElementValueArray(contractAnnotation, elementName, String.class, true);
    return result;
  }
}
