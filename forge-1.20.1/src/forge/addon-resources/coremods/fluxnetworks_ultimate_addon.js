var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var Type = Java.type('org.objectweb.asm.Type');
var TypePath = Java.type('org.objectweb.asm.TypePath');
var Handle = Java.type('org.objectweb.asm.Handle');
var ArrayList = Java.type('java.util.ArrayList');

var FieldNode = Java.type('org.objectweb.asm.tree.FieldNode');
var MethodNode = Java.type('org.objectweb.asm.tree.MethodNode');
var ParameterNode = Java.type('org.objectweb.asm.tree.ParameterNode');
var TypeAnnotationNode = Java.type('org.objectweb.asm.tree.TypeAnnotationNode');
var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
var IntInsnNode = Java.type('org.objectweb.asm.tree.IntInsnNode');
var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
var TypeInsnNode = Java.type('org.objectweb.asm.tree.TypeInsnNode');
var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var InvokeDynamicInsnNode = Java.type('org.objectweb.asm.tree.InvokeDynamicInsnNode');
var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
var LdcInsnNode = Java.type('org.objectweb.asm.tree.LdcInsnNode');
var IincInsnNode = Java.type('org.objectweb.asm.tree.IincInsnNode');
var TableSwitchInsnNode = Java.type('org.objectweb.asm.tree.TableSwitchInsnNode');
var LookupSwitchInsnNode = Java.type('org.objectweb.asm.tree.LookupSwitchInsnNode');
var MultiANewArrayInsnNode = Java.type('org.objectweb.asm.tree.MultiANewArrayInsnNode');
var TryCatchBlockNode = Java.type('org.objectweb.asm.tree.TryCatchBlockNode');

function makeStringList(values) {
    var result = new ArrayList();
    for (var index = 0; index < values.length; index++) {
        result.add(values[index]);
    }
    return result;
}

// Nashorn parses JSON numbers as doubles; this boxes a signed 32-bit value as Integer.
function asInt(value) {
    return Java.to([value | 0], 'int[]')[0];
}

function populateAnnotation(visitor, data) {
    for (var index = 0; index < data.v.length; index++) {
        var entry = data.v[index];
        writeAnnotationValue(visitor, entry[0], entry[1]);
    }
    visitor.visitEnd();
}

function writeAnnotationValue(visitor, name, data) {
    if (data.k === 's') {
        visitor.visit(name, data.v);
        return;
    }
    if (data.k === 'i' || data.k === 'z') {
        visitor.visit(name, asInt(data.v));
        return;
    }
    if (data.k === 't') {
        visitor.visit(name, Type.getType(data.d));
        return;
    }
    if (data.k === 'e') {
        visitor.visitEnum(name, data.d, data.v);
        return;
    }
    if (data.k === 'a') {
        var child = visitor.visitAnnotation(name, data.v.d);
        populateAnnotation(child, data.v);
        return;
    }
    if (data.k === 'r') {
        var array = visitor.visitArray(name);
        for (var index = 0; index < data.v.length; index++) {
            writeAnnotationValue(array, null, data.v[index]);
        }
        array.visitEnd();
        return;
    }
    throw new Error('Unsupported annotation payload: ' + data.k);
}

function makeAnnotations(values) {
    if (values.length === 0) {
        return null;
    }
    var result = new ArrayList();
    for (var index = 0; index < values.length; index++) {
        var data = values[index];
        // TypeAnnotationNode is also an AnnotationNode and is permitted by Forge's coremod filter.
        var annotation = new TypeAnnotationNode(0, null, data.d);
        populateAnnotation(annotation, data);
        result.add(annotation);
    }
    return result;
}

function makeTypeAnnotations(values) {
    if (values.length === 0) {
        return null;
    }
    var result = new ArrayList();
    for (var index = 0; index < values.length; index++) {
        var data = values[index];
        var path = data.p === null ? null : TypePath.fromString(data.p);
        var annotation = new TypeAnnotationNode(data.r, path, data.d);
        populateAnnotation(annotation, data);
        result.add(annotation);
    }
    return result;
}

function makeHandle(data) {
    return new Handle(data.t, data.p, data.n, data.d, data.i);
}

function bootstrapConstant(data) {
    if (data.k === 'i') {
        return asInt(data.v);
    }
    if (data.k === 's') {
        return data.v;
    }
    if (data.k === 't') {
        return Type.getType(data.d);
    }
    if (data.k === 'h') {
        return makeHandle(data);
    }
    throw new Error('Unsupported bootstrap constant: ' + data.k);
}

function appendInt(instructions, value) {
    value = value | 0;
    if (value === -1) {
        instructions.add(new InsnNode(Opcodes.ICONST_M1));
    } else if (value >= 0 && value <= 5) {
        instructions.add(new InsnNode(Opcodes.ICONST_0 + value));
    } else if (value >= -128 && value <= 127) {
        instructions.add(new IntInsnNode(Opcodes.BIPUSH, value));
    } else if (value >= -32768 && value <= 32767) {
        instructions.add(new IntInsnNode(Opcodes.SIPUSH, value));
    } else {
        instructions.add(new LdcInsnNode(asInt(value)));
    }
}

function appendUnsigned16(instructions, value) {
    if (value <= 32767) {
        appendInt(instructions, value);
    } else {
        appendInt(instructions, 1);
        appendInt(instructions, 16);
        instructions.add(new InsnNode(Opcodes.ISHL));
        appendInt(instructions, value - 65536);
        instructions.add(new InsnNode(Opcodes.IADD));
    }
}

function appendLong(instructions, data) {
    appendInt(instructions, data.h);
    instructions.add(new InsnNode(Opcodes.I2L));
    appendInt(instructions, 32);
    instructions.add(new InsnNode(Opcodes.LSHL));

    var low = data.l;
    if (low < 0) {
        low += 4294967296;
    }
    appendUnsigned16(instructions, Math.floor(low / 65536));
    instructions.add(new InsnNode(Opcodes.I2L));
    appendInt(instructions, 16);
    instructions.add(new InsnNode(Opcodes.LSHL));
    appendUnsigned16(instructions, low % 65536);
    instructions.add(new InsnNode(Opcodes.I2L));
    instructions.add(new InsnNode(Opcodes.LOR));
    instructions.add(new InsnNode(Opcodes.LOR));
}

function appendLdc(instructions, data) {
    if (data.k === 'i') {
        instructions.add(new LdcInsnNode(asInt(data.v)));
        return;
    }
    if (data.k === 's') {
        instructions.add(new LdcInsnNode(data.v));
        return;
    }
    if (data.k === 't') {
        instructions.add(new LdcInsnNode(Type.getType(data.d)));
        return;
    }
    if (data.k === 'h') {
        instructions.add(new LdcInsnNode(makeHandle(data)));
        return;
    }
    if (data.k === 'j') {
        appendLong(instructions, data);
        return;
    }
    if (data.k === 'f') {
        appendInt(instructions, data.v);
        instructions.add(new MethodInsnNode(
                Opcodes.INVOKESTATIC,
                'java/lang/Float',
                'intBitsToFloat',
                '(I)F',
                false));
        return;
    }
    if (data.k === 'd') {
        appendLong(instructions, data);
        instructions.add(new MethodInsnNode(
                Opcodes.INVOKESTATIC,
                'java/lang/Double',
                'longBitsToDouble',
                '(J)D',
                false));
        return;
    }
    throw new Error('Unsupported LDC payload: ' + data.k);
}

function labelFor(labels, id) {
    var label = labels[id];
    if (label === undefined) {
        label = new LabelNode();
        labels[id] = label;
    }
    return label;
}

function makeLabels(values, labels) {
    var result = [];
    for (var index = 0; index < values.length; index++) {
        result.push(labelFor(labels, values[index]));
    }
    return result;
}

function makeInvokeDynamic(data) {
    var bootstrap = makeHandle(data.b);
    var values = [];
    for (var index = 0; index < data.x.length; index++) {
        values.push(bootstrapConstant(data.x[index]));
    }
    switch (values.length) {
        case 0:
            return new InvokeDynamicInsnNode(data.n, data.d, bootstrap);
        case 1:
            return new InvokeDynamicInsnNode(data.n, data.d, bootstrap, values[0]);
        case 2:
            return new InvokeDynamicInsnNode(data.n, data.d, bootstrap, values[0], values[1]);
        case 3:
            return new InvokeDynamicInsnNode(data.n, data.d, bootstrap, values[0], values[1], values[2]);
        case 4:
            return new InvokeDynamicInsnNode(data.n, data.d, bootstrap, values[0], values[1], values[2], values[3]);
        case 5:
            return new InvokeDynamicInsnNode(data.n, data.d, bootstrap, values[0], values[1], values[2], values[3], values[4]);
        case 6:
            return new InvokeDynamicInsnNode(data.n, data.d, bootstrap, values[0], values[1], values[2], values[3], values[4], values[5]);
        default:
            throw new Error('Unsupported bootstrap argument count: ' + values.length);
    }
}

function appendInstruction(instructions, data, labels) {
    if (data.o === 'i') {
        instructions.add(new InsnNode(data.a));
    } else if (data.o === 'in') {
        instructions.add(new IntInsnNode(data.a, data.v));
    } else if (data.o === 'vr') {
        instructions.add(new VarInsnNode(data.a, data.v));
    } else if (data.o === 'ty') {
        instructions.add(new TypeInsnNode(data.a, data.d));
    } else if (data.o === 'fd') {
        instructions.add(new FieldInsnNode(data.a, data.p, data.n, data.d));
    } else if (data.o === 'md') {
        instructions.add(new MethodInsnNode(data.a, data.p, data.n, data.d, data.i));
    } else if (data.o === 'id') {
        instructions.add(makeInvokeDynamic(data));
    } else if (data.o === 'jp') {
        instructions.add(new JumpInsnNode(data.a, labelFor(labels, data.l)));
    } else if (data.o === 'lb') {
        instructions.add(labelFor(labels, data.l));
    } else if (data.o === 'ld') {
        appendLdc(instructions, data.v);
    } else if (data.o === 'ii') {
        instructions.add(new IincInsnNode(data.v, data.i));
    } else if (data.o === 'ts') {
        instructions.add(new TableSwitchInsnNode(
                data.n,
                data.x,
                labelFor(labels, data.d),
                makeLabels(data.l, labels)));
    } else if (data.o === 'ls') {
        instructions.add(new LookupSwitchInsnNode(
                labelFor(labels, data.d),
                Java.to(data.k, 'int[]'),
                Java.to(makeLabels(data.l, labels), 'org.objectweb.asm.tree.LabelNode[]')));
    } else if (data.o === 'ma') {
        instructions.add(new MultiANewArrayInsnNode(data.d, data.n));
    } else {
        throw new Error('Unsupported instruction payload: ' + data.o);
    }
}

function makeMethod(data) {
    var method = new MethodNode();
    method.access = data.a;
    method.name = data.n;
    method.desc = data.d;
    method.signature = data.s;
    method.exceptions = makeStringList(data.e);

    if (data.p.length > 0) {
        method.parameters = new ArrayList();
        for (var parameterIndex = 0; parameterIndex < data.p.length; parameterIndex++) {
            var parameter = data.p[parameterIndex];
            method.parameters.add(new ParameterNode(parameter.n, parameter.a));
        }
    }
    method.visibleAnnotations = makeAnnotations(data.va);
    method.invisibleAnnotations = makeAnnotations(data.ia);
    method.visibleTypeAnnotations = makeTypeAnnotations(data.vta);
    method.invisibleTypeAnnotations = makeTypeAnnotations(data.ita);
    method.instructions = new InsnList();

    var labels = {};
    for (var instructionIndex = 0; instructionIndex < data.x.length; instructionIndex++) {
        appendInstruction(method.instructions, data.x[instructionIndex], labels);
    }
    method.tryCatchBlocks = new ArrayList();
    for (var tryCatchIndex = 0; tryCatchIndex < data.tc.length; tryCatchIndex++) {
        var block = data.tc[tryCatchIndex];
        method.tryCatchBlocks.add(new TryCatchBlockNode(
                labelFor(labels, block.s),
                labelFor(labels, block.e),
                labelFor(labels, block.h),
                block.t));
    }
    // The coremod transformation path uses COMPUTE_FRAMES, so these are recomputed by ModLauncher.
    method.maxStack = 0;
    method.maxLocals = 0;
    return method;
}

function fieldConstant(data) {
    if (data === null) {
        return null;
    }
    if (data.k === 'i' || data.k === 's') {
        return data.v;
    }
    // Long, float, and double constants are assigned in <clinit> below.
    return null;
}

function appendStaticFieldInitializers(node, pending) {
    if (pending.length === 0) {
        return;
    }

    var initializer = null;
    for (var index = 0; index < node.methods.size(); index++) {
        var candidate = node.methods.get(index);
        if (candidate.name === '<clinit>' && candidate.desc === '()V') {
            initializer = candidate;
            break;
        }
    }
    if (initializer === null) {
        initializer = new MethodNode();
        initializer.access = Opcodes.ACC_STATIC;
        initializer.name = '<clinit>';
        initializer.desc = '()V';
        initializer.instructions = new InsnList();
        initializer.instructions.add(new InsnNode(Opcodes.RETURN));
        node.methods.add(initializer);
    }

    var exit = initializer.instructions.getLast();
    while (exit !== null && exit.getOpcode() !== Opcodes.RETURN) {
        exit = exit.getPrevious();
    }
    if (exit === null) {
        throw new Error('Could not find <clinit> return in ' + node.name);
    }

    var additions = new InsnList();
    for (var pendingIndex = 0; pendingIndex < pending.length; pendingIndex++) {
        var field = pending[pendingIndex];
        appendLdc(additions, field.v);
        additions.add(new FieldInsnNode(Opcodes.PUTSTATIC, node.name, field.n, field.d));
    }
    initializer.instructions.insertBefore(exit, additions);
}

function applyPatch(node, patch) {
    node.version = patch.v;
    node.access = patch.a;
    node.name = patch.n;
    node.signature = patch.s;
    node.superName = patch.p;
    node.interfaces = makeStringList(patch.i);
    node.outerClass = patch.oc;
    node.outerMethod = patch.om;
    node.outerMethodDesc = patch.od;
    node.visibleAnnotations = makeAnnotations(patch.va);
    node.invisibleAnnotations = makeAnnotations(patch.ia);
    node.visibleTypeAnnotations = makeTypeAnnotations(patch.vta);
    node.invisibleTypeAnnotations = makeTypeAnnotations(patch.ita);
    node.nestHostClass = patch.nh;
    node.nestMembers = makeStringList(patch.nm);
    node.permittedSubclasses = makeStringList(patch.ps);

    node.fields = new ArrayList();
    var pendingInitializers = [];
    for (var fieldIndex = 0; fieldIndex < patch.f.length; fieldIndex++) {
        var data = patch.f[fieldIndex];
        var field = new FieldNode(data.a, data.n, data.d, data.s, fieldConstant(data.v));
        field.visibleAnnotations = makeAnnotations(data.va);
        field.invisibleAnnotations = makeAnnotations(data.ia);
        field.visibleTypeAnnotations = makeTypeAnnotations(data.vta);
        field.invisibleTypeAnnotations = makeTypeAnnotations(data.ita);
        node.fields.add(field);
        if (data.v !== null && data.v.k !== 'i' && data.v.k !== 's') {
            pendingInitializers.push(data);
        }
    }

    node.methods = new ArrayList();
    for (var methodIndex = 0; methodIndex < patch.m.length; methodIndex++) {
        node.methods.add(makeMethod(patch.m[methodIndex]));
    }
    appendStaticFieldInitializers(node, pendingInitializers);
    return node;
}

function makeTransformer(patch) {
    return function (classNode) {
        return applyPatch(classNode, patch);
    };
}

function initializeCoreMod() {
    var payload = ASMAPI.loadData('coremods/fluxnetworks_ultimate_addon_patches.json');
    if (payload.format !== 1) {
        throw new Error('Unsupported Flux Networks Ultimate Addon coremod payload format');
    }

    var result = {};
    var index = 0;
    for (var className in payload.classes) {
        if (payload.classes.hasOwnProperty(className)) {
            result['fluxnetworks_ultimate_addon_' + index] = {
                'target': {
                    'type': 'CLASS',
                    'name': className
                },
                'transformer': makeTransformer(payload.classes[className])
            };
            index++;
        }
    }
    return result;
}
