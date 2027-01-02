import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

function walkFiles(dir, extFilter, out = []) {
  if (!fs.existsSync(dir)) return out;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walkFiles(full, extFilter, out);
    } else if (extFilter(full)) {
      out.push(full);
    }
  }
  return out;
}

/**
 * Strips comments (including nested Kotlin block comments), string literals,
 * raw triple-quoted strings, and char literals while preserving line numbers.
 */
function stripKotlinLiteralsAndComments(src) {
  const out = [];
  let i = 0;
  const n = src.length;
  let blockDepth = 0;
  let inLine = false;
  let inStr = false;
  let inRaw = false;

  while (i < n) {
    const ch = src[i];
    if (inLine) {
      if (ch === '\n') {
        inLine = false;
        out.push('\n');
      } else {
        out.push(' ');
      }
      i += 1;
    } else if (blockDepth > 0) {
      if (ch === '/' && src[i + 1] === '*') {
        blockDepth += 1;
        out.push('  ');
        i += 2;
      } else if (ch === '*' && src[i + 1] === '/') {
        blockDepth -= 1;
        out.push('  ');
        i += 2;
      } else {
        out.push(ch === '\n' ? '\n' : ' ');
        i += 1;
      }
    } else if (inRaw) {
      if (ch === '"' && src[i + 1] === '"' && src[i + 2] === '"') {
        inRaw = false;
        out.push('   ');
        i += 3;
      } else {
        out.push(ch === '\n' ? '\n' : ' ');
        i += 1;
      }
    } else if (inStr) {
      if (ch === '\\') {
        out.push('  ');
        i += 2;
      } else if (ch === '"') {
        inStr = false;
        out.push(' ');
        i += 1;
      } else {
        out.push(ch === '\n' ? '\n' : ' ');
        i += 1;
      }
    } else {
      if (ch === '/' && src[i + 1] === '/') {
        inLine = true;
        out.push('  ');
        i += 2;
      } else if (ch === '/' && src[i + 1] === '*') {
        blockDepth += 1;
        out.push('  ');
        i += 2;
      } else if (ch === '"' && src[i + 1] === '"' && src[i + 2] === '"') {
        inRaw = true;
        out.push('   ');
        i += 3;
      } else if (ch === '"') {
        inStr = true;
        out.push(' ');
        i += 1;
      } else if (ch === "'") {
        out.push(' ');
        i += 1;
        if (i < n && src[i] === '\\') {
          out.push('  ');
          i += 2;
        } else if (i < n) {
          out.push(' ');
          i += 1;
        }
        if (i < n && src[i] === "'") {
          out.push(' ');
          i += 1;
        }
      } else {
        out.push(ch);
        i += 1;
      }
    }
  }
  return { stripped: out.join(''), unclosedBlock: blockDepth > 0, unclosedStr: inStr || inRaw };
}

function lineNumberAt(text, idx) {
  let line = 1;
  for (let i = 0; i < idx; i++) {
    if (text[i] === '\n') line += 1;
  }
  return line;
}

function findMatchingParen(s, openIdx) {
  let depth = 0;
  for (let i = openIdx; i < s.length; i++) {
    if (s[i] === '(') depth += 1;
    else if (s[i] === ')') {
      depth -= 1;
      if (depth === 0) return i;
    }
  }
  return -1;
}

function splitTopLevelCommas(s) {
  const parts = [];
  let cur = '';
  let dp = 0;
  let db = 0;
  let dc = 0;
  let dg = 0;
  for (let i = 0; i < s.length; i++) {
    const ch = s[i];
    const prev = s[i - 1] || '';
    const next = s[i + 1] || '';
    if (ch === '(') dp += 1;
    else if (ch === ')') dp = Math.max(0, dp - 1);
    else if (ch === '[') db += 1;
    else if (ch === ']') db = Math.max(0, db - 1);
    else if (ch === '{') dc += 1;
    else if (ch === '}') dc = Math.max(0, dc - 1);
    else if (ch === '<' && next !== '=' && next !== ' ' && prev !== ' ') dg += 1;
    else if (ch === '>' && prev !== '=' && prev !== '-' && prev !== ' ' && next !== '=') dg = Math.max(0, dg - 1);
    else if (ch === ',' && dp === 0 && db === 0 && dc === 0 && dg === 0) {
      parts.push(cur);
      cur = '';
      continue;
    }
    cur += ch;
  }
  if (cur.length > 0) parts.push(cur);
  return parts;
}

const MATH_SYMBOLS = [
  'abs', 'sin', 'cos', 'tan', 'asin', 'acos', 'atan', 'atan2',
  'sqrt', 'pow', 'min', 'max', 'floor', 'ceil', 'round', 'hypot',
  'ln', 'log10', 'exp', 'sign', 'PI',
];

const MATH_EXTENSION_SYMBOLS = [
  'roundToInt', 'roundToLong', 'pow', 'nextUp', 'nextDown', 'truncate', 'withSign',
];

const COMMON_EXPLICIT_IMPORTS = {
  GLES20: 'android.opengl.GLES20',
  GLES30: 'android.opengl.GLES30',
  Matrix: 'android.opengl.Matrix',
  Log: 'android.util.Log',
  SystemClock: 'android.os.SystemClock',
  ByteBuffer: 'java.nio.ByteBuffer',
  ByteOrder: 'java.nio.ByteOrder',
  FloatBuffer: 'java.nio.FloatBuffer',
  ShortBuffer: 'java.nio.ShortBuffer',
  IntBuffer: 'java.nio.IntBuffer',
};

const BUILTIN_TYPES = new Set([
  'Any', 'Unit', 'Nothing', 'Boolean', 'Byte', 'Short', 'Int', 'Long', 'Float', 'Double', 'Char', 'String',
  'Array', 'ByteArray', 'ShortArray', 'IntArray', 'LongArray', 'FloatArray', 'DoubleArray', 'CharArray', 'BooleanArray',
  'List', 'MutableList', 'Set', 'MutableSet', 'Map', 'MutableMap', 'Pair', 'Triple', 'Sequence', 'Iterable', 'Collection',
  'Comparable', 'Throwable', 'Exception', 'RuntimeException', 'IllegalArgumentException', 'IllegalStateException',
  'SecurityException', 'UnsupportedOperationException', 'IndexOutOfBoundsException', 'NullPointerException',
  'OutOfMemoryError', 'InterruptedException', 'Error', 'Enum', 'Annotation', 'Thread', 'Runnable', 'System',
  'Math', 'Runtime', 'StringBuilder', 'Object', 'Class', 'Charsets', 'Suppress', 'JvmStatic', 'JvmField',
  'JvmOverloads', 'Deprecated', 'Override', 'ArrayDeque', 'HashMap', 'LinkedHashMap', 'HashSet', 'ArrayList',
  'Result', 'Lazy', 'Regex', 'MatchResult', 'Number', 'CharSequence', 'AutoCloseable', 'Closeable',
  'ClosedFloatingPointRange', 'IntRange', 'LongRange', 'CharRange', 'R', 'BuildConfig', 'TODO',
]);

const WILDCARD_EXTERNAL_OK = new Set([
  'android.opengl', 'androidx.compose.ui.graphics', 'androidx.compose.runtime',
  'androidx.compose.foundation.layout', 'androidx.compose.material3', 'androidx.compose.ui',
  'androidx.compose.ui.text', 'androidx.compose.ui.unit', 'java.nio', 'java.io',
  'kotlinx.coroutines',
]);

export function runKotlinChecks(rootDir = process.cwd()) {
  const ROOT = rootDir;
  const APP_SRC_DIR = path.join(ROOT, 'app', 'src');
  const errors = [];
  const ktFiles = walkFiles(APP_SRC_DIR, (f) => f.endsWith('.kt')).sort();

  if (ktFiles.length === 0) {
    errors.push('No Kotlin files found under app/src.');
    return { errors, stats: { ktFiles: 0, singletons: 0, classes: 0, xmlFiles: 0 } };
  }

  const pkgSymbols = new Map();
  const projParams = new Map();
  const parsedFiles = [];

  for (const file of ktFiles) {
    const rel = path.relative(ROOT, file).replace(/\\/g, '/');
    const raw = fs.readFileSync(file, 'utf8');
    const { stripped, unclosedBlock, unclosedStr } = stripKotlinLiteralsAndComments(raw);

    if (unclosedBlock) errors.push(`${rel}: unclosed block comment /* ... */`);
    if (unclosedStr) errors.push(`${rel}: unclosed string literal`);

    // Check bracket balance
    const stack = [];
    const pairs = { ')': '(', '}': '{', ']': '[' };
    for (let i = 0; i < stripped.length; i++) {
      const ch = stripped[i];
      if (ch === '(' || ch === '{' || ch === '[') {
        stack.push({ ch, idx: i });
      } else if (ch === ')' || ch === '}' || ch === ']') {
        if (stack.length === 0 || stack[stack.length - 1].ch !== pairs[ch]) {
          errors.push(`${rel}:${lineNumberAt(stripped, i)}: unexpected closing '${ch}'`);
          break;
        }
        stack.pop();
      }
    }
    if (stack.length > 0) {
      const top = stack[stack.length - 1];
      errors.push(`${rel}:${lineNumberAt(stripped, top.idx)}: unclosed '${top.ch}'`);
    }

    const pkgMatch = stripped.match(/^\s*package\s+([A-Za-z0-9_.]+)/m);
    const pkg = pkgMatch ? pkgMatch[1] : '';

    const decls = new Set();
    for (const m of stripped.matchAll(/\b(?:class|interface|object|enum\s+class|typealias|fun|val|var)\s+([A-Z][A-Za-z0-9_]*)/g)) {
      decls.add(m[1]);
    }
    if (!pkgSymbols.has(pkg)) pkgSymbols.set(pkg, new Set());
    for (const d of decls) pkgSymbols.get(pkg).add(d);

    // Collect project function / class constructor parameter names
    for (const m of stripped.matchAll(/\b(?:fun|class|interface)\s+(?:<[^>]+>\s*)?(?:[A-Za-z_]\w*\.)?([A-Za-z_]\w*)\s*(?:<[^>]+>\s*)?(?:constructor\s*)?\(/g)) {
      const name = m[1];
      const pStart = m.index + m[0].length;
      const pEnd = findMatchingParen(stripped, pStart - 1);
      if (pEnd < 0) continue;
      const paramsStr = stripped.slice(pStart, pEnd);
      if (!projParams.has(name)) projParams.set(name, new Set());
      const pSet = projParams.get(name);
      for (const arg of splitTopLevelCommas(paramsStr)) {
        const am = arg.match(/\b([A-Za-z_]\w*)\s*:/);
        if (am) pSet.add(am[1]);
      }
    }

    parsedFiles.push({ file, rel, raw, stripped, pkg, decls });
  }

for (const { rel, raw, stripped, pkg, decls } of parsedFiles) {
  const importedNames = new Set();
  const wildcardPkgs = new Set();
  const importFulls = new Set();

  for (const m of raw.matchAll(/^\s*import\s+([A-Za-z0-9_.*]+)(?:\s+as\s+([A-Za-z_]\w*))?/gm)) {
    const imp = m[1];
    const alias = m[2];
    importFulls.add(imp);
    if (imp.endsWith('.*')) {
      wildcardPkgs.add(imp.slice(0, -2));
    } else if (alias) {
      importedNames.add(alias);
    } else {
      importedNames.add(imp.split('.').pop());
    }
  }

  const body = stripped.replace(/^\s*(?:package|import)\s+.*$/gm, (line) => ' '.repeat(line.length));
  const localFuns = new Set();
  for (const m of body.matchAll(/\bfun\s+([A-Za-z_]\w*)\s*\(/g)) {
    localFuns.add(m[1]);
  }

  // 1. Check kotlin.math.* imports
  const hasMathStar = wildcardPkgs.has('kotlin.math');
  if (!hasMathStar) {
    for (const sym of MATH_SYMBOLS) {
      if (importFulls.has(`kotlin.math.${sym}`) || localFuns.has(sym)) continue;
      const re = sym === 'PI'
        ? /(?<![.\w])PI(?![\w])/g
        : new RegExp(`(?<![.\\w])${sym}\\s*\\(`, 'g');
      const m = re.exec(body);
      if (m) {
        errors.push(`${rel}:${lineNumberAt(body, m.index)}: missing 'import kotlin.math.${sym}'`);
      }
    }
    for (const extSym of MATH_EXTENSION_SYMBOLS) {
      if (importFulls.has(`kotlin.math.${extSym}`) || localFuns.has(extSym)) continue;
      const re = new RegExp(`\\.\\s*${extSym}\\s*\\(`, 'g');
      const m = re.exec(body);
      if (m) {
        errors.push(`${rel}:${lineNumberAt(body, m.index)}: missing 'import kotlin.math.${extSym}'`);
      }
    }
  }

  // 2. Check common GL / NIO / Android classes if used bare
  for (const [sym, fqn] of Object.entries(COMMON_EXPLICIT_IMPORTS)) {
    const pkgPrefix = fqn.slice(0, fqn.lastIndexOf('.'));
    if (importedNames.has(sym) || wildcardPkgs.has(pkgPrefix) || decls.has(sym)) continue;
    const re = new RegExp(`(?<![.\\w@])\\b${sym}\\b(?=\\s*[.(])`, 'g');
    const m = re.exec(body);
    if (m) {
      errors.push(`${rel}:${lineNumberAt(body, m.index)}: missing 'import ${fqn}'`);
    }
  }

  // 3. Check unresolved PascalCase project/JDK types (only in app/src/main to keep test mocks flexible)
  if (rel.startsWith('app/src/main/')) {
    const samePkg = pkgSymbols.get(pkg) || new Set();
    const tpNames = new Set();
    for (const m of body.matchAll(/<\s*([A-Z]\w*(?:\s*:\s*[^,>]+)?(?:\s*,\s*[A-Z]\w*(?:\s*:\s*[^,>]+)?)*)\s*>/g)) {
      for (const t of m[1].split(',')) {
        tpNames.add(t.trim().split(':')[0].trim());
      }
    }

    let hasExternalWildcard = false;
    for (const wp of wildcardPkgs) {
      if (WILDCARD_EXTERNAL_OK.has(wp)) {
        hasExternalWildcard = true;
        break;
      }
    }

    if (!hasExternalWildcard) {
      for (const m of body.matchAll(/(?<![.\w@])([A-Z][A-Za-z0-9_]*[a-z][A-Za-z0-9_]*)\b/g)) {
        const ident = m[1];
        if (
          BUILTIN_TYPES.has(ident) ||
          importedNames.has(ident) ||
          samePkg.has(ident) ||
          decls.has(ident) ||
          tpNames.has(ident)
        ) {
          continue;
        }
        let foundInWildcard = false;
        for (const wp of wildcardPkgs) {
          if (pkgSymbols.get(wp)?.has(ident)) {
            foundInWildcard = true;
            break;
          }
        }
        if (!foundInWildcard) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: unresolved symbol/type '${ident}' (missing import?)`);
        }
      }
    }
  }

  // 4. Validate named arguments on calls to project functions/constructors
  for (const m of body.matchAll(/\b([A-Za-z_]\w*)\s*\(/g)) {
    const cname = m[1];
    const validParams = projParams.get(cname);
    if (!validParams || validParams.size === 0) continue;
    const openIdx = m.index + m[0].length - 1;
    const closeIdx = findMatchingParen(body, openIdx);
    if (closeIdx < 0) continue;
    const argsStr = body.slice(openIdx + 1, closeIdx);
    for (const arg of splitTopLevelCommas(argsStr)) {
      const nm = arg.match(/^\s*([A-Za-z_]\w*)\s*=(?!=)/);
      if (nm && !validParams.has(nm[1])) {
        errors.push(
          `${rel}:${lineNumberAt(body, m.index)}: unknown named argument '${nm[1]}' in call to '${cname}' (known: ${[...validParams].sort().join(', ')})`
        );
      }
    }
  }
}

  const KOTLIN_STD_MEMBERS = new Set([
    'let', 'also', 'apply', 'run', 'with', 'takeIf', 'takeUnless',
    'copy', 'toString', 'hashCode', 'equals', 'component1', 'component2',
    'component3', 'component4', 'component5', 'isEmpty', 'isNotEmpty',
    'coerceIn', 'coerceAtLeast', 'coerceAtMost', 'isNaN', 'isFinite',
    'get', 'set', 'size', 'indices', 'forEach', 'forEachIndexed',
    'filter', 'filterNot', 'map', 'mapNotNull', 'flatMap', 'first',
    'firstOrNull', 'last', 'lastOrNull', 'any', 'all', 'none', 'find',
    'count', 'sumOf', 'maxOf', 'minOf', 'sortedBy', 'sortedByDescending',
    'contains', 'toList', 'toMutableList', 'toSet', 'toMap', 'javaClass',
    'Companion', 'values', 'valueOf', 'entries', 'name', 'ordinal',
  ]);

  return runSemanticAndXmlChecks(ROOT, APP_SRC_DIR, errors, ktFiles, parsedFiles, KOTLIN_STD_MEMBERS);
}

/**
 * Finds the matching closing brace '}' for the '{' at openIdx.
 */
function findMatchingBrace(s, openIdx) {
  let depth = 0;
  for (let i = openIdx; i < s.length; i++) {
    if (s[i] === '{') depth += 1;
    else if (s[i] === '}') {
      depth -= 1;
      if (depth === 0) return i;
    }
  }
  return -1;
}

/**
 * Collects top-level members (depth 1 inside class body) plus primary constructor val/var fields.
 */
function extractClassInfo(stripped, className, startIdx) {
  let i = startIdx;
  while (i < stripped.length && /\s/.test(stripped[i])) i += 1;

  // Handle inheritance/constructor annotations like 'private constructor' or '@Foo'
  const ctorKw = stripped.slice(i).match(/^(?:(?:private|internal|protected|public)\s+)?constructor\b/);
  if (ctorKw) {
    i += ctorKw[0].length;
    while (i < stripped.length && /\s/.test(stripped[i])) i += 1;
  }

  const members = new Set();
  const privateMembers = new Set();
  const privateSetProps = new Set();
  const propTypes = new Map();
  const inlineFuns = [];
  const seenProps = new Set();
  const duplicateProps = [];
  if (stripped[i] === '(') {
    const pEnd = findMatchingParen(stripped, i);
    if (pEnd >= 0) {
      const pStr = stripped.slice(i + 1, pEnd);
      for (const arg of splitTopLevelCommas(pStr)) {
        const am = arg.match(/\b(private\s+)?(?:val|var)\s+([A-Za-z_]\w*)\s*:\s*([A-Z][A-Za-z0-9_]*)/);
        if (am) {
          const isPriv = Boolean(am[1]);
          const pName = am[2];
          members.add(pName);
          propTypes.set(pName, am[3]);
          if (isPriv) privateMembers.add(pName);
          if (/\bprivate\s+set\b/.test(arg)) privateSetProps.add(pName);
          if (seenProps.has(pName)) {
            duplicateProps.push({ name: pName, index: i + 1 });
          } else {
            seenProps.add(pName);
          }
        }
      }
      i = pEnd + 1;
    }
  }

  // Skip optional supertypes / where clause until '{' or newline with new decl
  let hasSupertype = false;
  while (i < stripped.length) {
    const ch = stripped[i];
    if (ch === '{') break;
    if (ch === ':') hasSupertype = true;
    if (ch === '\n') {
      const rest = stripped.slice(i + 1).match(/^\s*(?:data\s+|sealed\s+|open\s+|abstract\s+|enum\s+|private\s+|internal\s+|protected\s+|public\s+)?(?:class|interface|object|fun|val|var|typealias)\b/);
      if (rest) return { members, privateMembers, privateSetProps, propTypes, inlineFuns, companion: new Set(), hasSupertype, duplicateProps };
    }
    i += 1;
  }

  const companion = new Set();
  if (i < stripped.length && stripped[i] === '{') {
    const bEnd = findMatchingBrace(stripped, i);
    if (bEnd >= 0) {
      const body = stripped.slice(i + 1, bEnd);
      let depth = 0;
      let j = 0;
      while (j < body.length) {
        if (depth === 0) {
          const slice = body.slice(j);
          const compM = slice.match(/^companion\s+object(?:\s+[A-Za-z_]\w*)?\s*\{/);
          if (compM) {
            const cOpen = j + compM[0].length - 1;
            const cClose = findMatchingBrace(body, cOpen);
            if (cClose >= 0) {
              const cBody = body.slice(cOpen + 1, cClose);
              for (const m of cBody.matchAll(/\b(?:const\s+)?(?:val|var)\s+(?:<[^>]+>\s*)?([A-Za-z_]\w*)\s*(?::|=|\n)/g)) {
                companion.add(m[1]);
              }
              for (const m of cBody.matchAll(/\bfun\s+(?:<[^>]+>\s*)?([A-Za-z_]\w*)\s*\(/g)) {
                companion.add(m[1]);
              }
              j = cClose + 1;
              continue;
            }
          }
          const propM = slice.match(/^((?:(?:const|override|internal|private|protected|public|lateinit|open|final|@PublishedApi|@Volatile)\s+)*)(?:val|var)\s+(?:<[^>]+>\s*)?(?:([A-Za-z_]\w*)\.)?([A-Za-z_]\w*)\s*(?::|=)/);
          if (propM && (j === 0 || !/\w/.test(body[j - 1]))) {
            const mods = propM[1] || '';
            const recv = propM[2];
            const pName = propM[3];
            const afterColon = slice.slice(propM[0].length);
            const tMatch = propM[0].endsWith(':') ? afterColon.match(/^\s*([A-Z][A-Za-z0-9_]*)/) : null;
            const pType = tMatch ? tMatch[1] : null;
            members.add(pName);
            if (pType) propTypes.set(pName, pType);
            if (!recv) {
              if (/\bprivate\b/.test(mods) && !/\b@PublishedApi\b/.test(mods)) {
                privateMembers.add(pName);
              }
              const rawLines = slice.slice(propM[0].length).split('\n');
              let propTail = rawLines[0] || '';
              for (let li = 1; li < Math.min(rawLines.length, 3); li++) {
                const ln = rawLines[li];
                if (/^\s*$/.test(ln)) continue;
                if (/^\s*(?:private|internal|protected)\s+(?:set|get)\b/.test(ln)) {
                  propTail += '\n' + ln;
                  continue;
                }
                if (/^\s*(?:(?:override|internal|private|protected|public|lateinit|const|open|final|suspend|inline)\s+)*(?:val|var|fun|class|object|interface|init|companion)\b|^\s*\}/.test(ln)) {
                  break;
                }
                propTail += '\n' + ln;
              }
              if (/\bprivate\s+set\b/.test(propTail)) {
                privateSetProps.add(pName);
              }
              if (seenProps.has(pName)) {
                duplicateProps.push({ name: pName, index: i + 1 + j });
              } else {
                seenProps.add(pName);
              }
            }
            j += propM[0].length;
            continue;
          }
          const funM = slice.match(/^((?:(?:override|internal|private|protected|public|inline|infix|operator|suspend|open|final|tailrec|@PublishedApi)\s+)*)fun\s+(?:<[^>]+>\s*)?(?:[A-Za-z_]\w*\.)?([A-Za-z_]\w*)\s*\(/);
          if (funM && (j === 0 || !/\w/.test(body[j - 1]))) {
            const mods = funM[1] || '';
            const fnName = funM[2];
            members.add(fnName);
            if (/\bprivate\b/.test(mods) && !/\b@PublishedApi\b/.test(mods)) {
              privateMembers.add(fnName);
            }
            if (/\binline\b/.test(mods) && !/\bprivate\b/.test(mods)) {
              const pOpen = j + funM[0].length - 1;
              const pClose = findMatchingParen(body, pOpen);
              if (pClose >= 0) {
                const paramsStr = body.slice(pOpen + 1, pClose);
                const paramNames = new Set();
                for (const arg of splitTopLevelCommas(paramsStr)) {
                  const am = arg.match(/\b([A-Za-z_]\w*)\s*:/);
                  if (am) paramNames.add(am[1]);
                }
                let bStart = pClose + 1;
                while (bStart < body.length && body[bStart] !== '{' && body[bStart] !== '\n') bStart += 1;
                if (body[bStart] !== '{') {
                  const eqOrBrace = body.slice(pClose + 1).search(/[{=]/);
                  if (eqOrBrace >= 0 && body[pClose + 1 + eqOrBrace] === '{') bStart = pClose + 1 + eqOrBrace;
                }
                if (body[bStart] === '{') {
                  const fClose = findMatchingBrace(body, bStart);
                  if (fClose >= 0) {
                    inlineFuns.push({
                      name: fnName,
                      paramNames,
                      fnBody: body.slice(bStart + 1, fClose),
                      index: i + 1 + bStart + 1,
                    });
                  }
                }
              }
            }
            j += funM[0].length;
            continue;
          }
          const nestedM = slice.match(/^(?:(?:enum|data|sealed|inner|private|internal|protected|public|abstract|open)\s+)*(?:class|object|interface)\s+([A-Za-z_]\w*)\b/);
          if (nestedM && (j === 0 || !/\w/.test(body[j - 1]))) {
            members.add(nestedM[1]);
            let nj = j + nestedM[0].length;
            while (nj < body.length && /\s/.test(body[nj])) nj += 1;
            const nCtor = body.slice(nj).match(/^(?:(?:private|internal|protected|public)\s+)?constructor\b/);
            if (nCtor) {
              nj += nCtor[0].length;
              while (nj < body.length && /\s/.test(body[nj])) nj += 1;
            }
            if (body[nj] === '(') {
              const npEnd = findMatchingParen(body, nj);
              if (npEnd >= 0) {
                j = npEnd + 1;
                continue;
              }
            }
            j = nj;
            continue;
          }
        }
        if (body[j] === '{') depth += 1;
        else if (body[j] === '}') depth = Math.max(0, depth - 1);
        j += 1;
      }
    }
  }

  return { members, privateMembers, privateSetProps, propTypes, inlineFuns, companion, hasSupertype, duplicateProps };
}

function runSemanticAndXmlChecks(ROOT, APP_SRC_DIR, errors, ktFiles, parsedFiles, KOTLIN_STD_MEMBERS) {
  // 5. Collect Android string resources for R.string.* verification
  const resStrings = new Set();
  const stringsXmlPath = path.join(APP_SRC_DIR, 'main', 'res', 'values', 'strings.xml');
  if (fs.existsSync(stringsXmlPath)) {
    const sXml = fs.readFileSync(stringsXmlPath, 'utf8').replace(/<!--[\s\S]*?-->/g, '');
    for (const m of sXml.matchAll(/<string\s+[^>]*name="([^"]+)"/g)) {
      resStrings.add(m[1]);
    }
  }

  // 6. Build class/object/companion/singleton/enum/sealed/function tables from app/src/main
  const classTable = new Map(); // ClassName -> { members, privateMembers, privateSetProps, propTypes, inlineFuns, companion, hasSupertype, isData, isObject, file, fileCount }
  const topLevelSingletons = new Map(); // VAR_NAME -> ClassName
  const extMembersByType = new Map(); // TypeName -> Set<memberName>
  const enumEntriesMap = new Map(); // EnumName -> Set<ENTRY>
  const sealedSubclassesMap = new Map(); // SealedName -> Set<SubName>
  const uniqueFunSigs = new Map(); // fnName -> { minArgs, maxArgs, paramTypes, file, ambiguous }

  for (const { rel, stripped } of parsedFiles) {
    if (!rel.startsWith('app/src/main/')) continue;

    // Extension functions & properties: fun Type.name( / val Type.name
    for (const m of stripped.matchAll(/\bfun\s+(?:<[^>]+>\s*)?([A-Z][A-Za-z0-9_]*)\s*\.\s*([A-Za-z_]\w*)\s*\(/g)) {
      if (!extMembersByType.has(m[1])) extMembersByType.set(m[1], new Set());
      extMembersByType.get(m[1]).add(m[2]);
    }
    for (const m of stripped.matchAll(/\b(?:val|var)\s+(?:<[^>]+>\s*)?([A-Z][A-Za-z0-9_]*)\s*\.\s*([A-Za-z_]\w*)\s*:/g)) {
      if (!extMembersByType.has(m[1])) extMembersByType.set(m[1], new Set());
      extMembersByType.get(m[1]).add(m[2]);
    }

    // Collect top-level / nested enum class declarations
    for (const em of stripped.matchAll(/\benum\s+class\s+([A-Z][A-Za-z0-9_]*)\b[^\{;]*\{/g)) {
      const enumName = em[1];
      const oOpen = em.index + em[0].length - 1;
      const oClose = findMatchingBrace(stripped, oOpen);
      if (oClose < 0) continue;
      let oBody = stripped.slice(oOpen + 1, oClose);
      const semiIdx = oBody.indexOf(';');
      if (semiIdx >= 0) oBody = oBody.slice(0, semiIdx);
      const entries = new Set();
      for (const part of splitTopLevelCommas(oBody)) {
        const entryM = part.match(/^\s*([A-Z][A-Z0-9_]*)\b/);
        if (entryM) entries.add(entryM[1]);
      }
      if (entries.size > 0) enumEntriesMap.set(enumName, entries);
    }

    // Collect sealed interface / sealed class declarations + direct subtypes in the same file
    for (const sm of stripped.matchAll(/\bsealed\s+(?:interface|class)\s+([A-Z][A-Za-z0-9_]*)\b/g)) {
      const sealedName = sm[1];
      if (!sealedSubclassesMap.has(sealedName)) sealedSubclassesMap.set(sealedName, new Set());
      const subSet = sealedSubclassesMap.get(sealedName);
      const subRe = new RegExp(
        `\\b(?:data\\s+class|data\\s+object|class|object)\\s+([A-Z][A-Za-z0-9_]*)\\b[^\\n{]*?:[^\\n{]*?\\b${sealedName}\\b`,
        'g'
      );
      for (const subM of stripped.matchAll(subRe)) {
        subSet.add(subM[1]);
      }
    }

    // Collect project function signatures for arity & obvious type-order validation
    let curBraceDepth = 0;
    const funRe = /(?:^|\n)[ \t]*((?:(?:override|internal|private|protected|public|inline|suspend|open|final|@Composable)\s+)*)fun\s+(?:([A-Z][A-Za-z0-9_]*)\s*\.\s*)?([a-z][A-Za-z0-9_]*)\s*\(/g;
    // Precompute brace depth at line starts to distinguish top-level functions from class members
    const lineDepths = new Map();
    let scanD = 0;
    lineDepths.set(0, 0);
    for (let si = 0; si < stripped.length; si++) {
      if (stripped[si] === '{') scanD += 1;
      else if (stripped[si] === '}') scanD = Math.max(0, scanD - 1);
      else if (stripped[si] === '\n') lineDepths.set(si + 1, scanD);
    }
    for (const fm of stripped.matchAll(funRe)) {
      const mods = fm[1] || '';
      const recv = fm[2];
      const fnName = fm[3];
      const lineStart = fm[0].startsWith('\n') ? fm.index + 1 : fm.index;
      const isTopLevel = (lineDepths.get(lineStart) || 0) === 0;
      if (recv || /\boverride\b/.test(mods)) {
        uniqueFunSigs.set(fnName, { ambiguous: true });
        continue;
      }
      const pOpen = fm.index + fm[0].length - 1;
      const pClose = findMatchingParen(stripped, pOpen);
      if (pClose < 0) continue;
      const pStr = stripped.slice(pOpen + 1, pClose);
      const parts = pStr.trim().length === 0 ? [] : splitTopLevelCommas(pStr);
      let hasVararg = false;
      let minArgs = 0;
      const paramTypes = [];
      for (const arg of parts) {
        if (/\bvararg\b/.test(arg)) {
          hasVararg = true;
          break;
        }
        const hasDefault = /=/.test(arg);
        if (!hasDefault) minArgs += 1;
        const tm = arg.match(/:\s*(?:@\w+(?:\([^)]*\))?\s+)*([A-Z][A-Za-z0-9_]*|\([^)]*\)\s*->)/);
        paramTypes.push(tm ? tm[1] : '');
      }
      const prev = uniqueFunSigs.get(fnName);
      if (hasVararg || prev) {
        uniqueFunSigs.set(fnName, { ambiguous: true });
      } else {
        uniqueFunSigs.set(fnName, {
          ambiguous: false,
          minArgs,
          maxArgs: parts.length,
          paramTypes,
          file: rel,
          isTopLevel,
        });
      }
    }

    // Class & object declarations
    const declRe = /(?:^|\n)[ \t]*(?:@[A-Za-z_]\w*(?:\([^)]*\))?[ \t]*\n[ \t]*)*(?:(?:data|sealed|enum|open|abstract|private|internal|protected|public|annotation|value)\s+)*(class|interface|object)\s+([A-Z][A-Za-z0-9_]*)\b/g;
    for (const m of stripped.matchAll(declRe)) {
      const hdr = m[0];
      const isObject = m[1] === 'object';
      const isInterface = m[1] === 'interface';
      const isEnum = /\benum\s+class\b/.test(hdr);
      const isOpenOrSealed = /\b(?:open|abstract|sealed)\s+/.test(hdr);
      const isData = /\bdata\s+class\b/.test(hdr);
      const name = m[2];
      const info = extractClassInfo(stripped, name, m.index + hdr.length);
      for (const dup of info.duplicateProps) {
        errors.push(`${rel}:${lineNumberAt(stripped, dup.index)}: duplicate property declaration '${dup.name}' in '${name}'`);
      }
      // Check public/internal inline functions accessing private members of the same class
      for (const inl of info.inlineFuns) {
        const localNames = new Set(inl.paramNames);
        for (const lm of inl.fnBody.matchAll(/\b(?:val|var)\s+([A-Za-z_]\w*)\b/g)) {
          localNames.add(lm[1]);
        }
        for (const priv of info.privateMembers) {
          if (localNames.has(priv)) continue;
          const useRe = new RegExp(`(?:^|[^.\\w]|\\bthis\\.)${priv}\\b`, 'g');
          const um = useRe.exec(inl.fnBody);
          if (um) {
            errors.push(`${rel}:${lineNumberAt(stripped, inl.index + um.index)}: NON_PUBLIC_CALL_FROM_PUBLIC_INLINE — inline fun '${inl.name}' accesses private member '${priv}' in '${name}' (mark '@PublishedApi internal')`);
          }
        }
      }
      const existing = classTable.get(name);
      if (existing) {
        for (const x of info.members) existing.members.add(x);
        for (const x of info.privateMembers) existing.privateMembers.add(x);
        for (const x of info.privateSetProps) existing.privateSetProps.add(x);
        for (const [k, v] of info.propTypes.entries()) existing.propTypes.set(k, v);
        for (const x of info.companion) existing.companion.add(x);
        existing.hasSupertype = existing.hasSupertype || info.hasSupertype;
        existing.isData = existing.isData || isData;
        existing.isInterface = existing.isInterface || isInterface;
        existing.isEnum = existing.isEnum || isEnum;
        existing.isOpenOrSealed = existing.isOpenOrSealed || isOpenOrSealed;
        existing.fileCount += 1;
      } else {
        classTable.set(name, {
          ...info,
          isData,
          isObject,
          isInterface,
          isEnum,
          isOpenOrSealed,
          file: rel,
          fileCount: 1,
        });
      }
    }

    // Top-level singleton val NAME = ClassName(...)
    for (const m of stripped.matchAll(/(?:^|\n)[ \t]*(?:(?:public|internal)\s+)?val\s+([A-Z][A-Z0-9_]{2,})\s*(?::\s*([A-Z][A-Za-z0-9_]*))?\s*=\s*([A-Z][A-Za-z0-9_]*)\s*\(/g)) {
      const lStart = m[0].startsWith('\n') ? m.index + 1 : m.index;
      if ((lineDepths.get(lStart) || 0) !== 0) continue;
      const varName = m[1];
      const typeName = m[2] || m[3];
      if (typeName) topLevelSingletons.set(varName, typeName);
    }
  }

  // Merge extension members into classTable
  for (const [typeName, exts] of extMembersByType.entries()) {
    const entry = classTable.get(typeName);
    if (entry) {
      for (const x of exts) entry.members.add(x);
    }
  }

  // 7. Semantic checks across all Kotlin files
  const CHECKED_MEMBER_TYPES = new Set([
    'Level1Config',
    'Level1RuntimeDebugState',
    'Level1DebugSnapshot',
    'CatacombStairMeta',
    'CatacombDebugConfig',
    'CatacombMapSnapshot',
    'CatacombData',
    'CatacombGenParams',
    'CatacombRoomParams',
    'CatacombEnemyParams',
    'CatacombLightingParams',
    'CatacombLootParams',
    'DevTuningConfig',
    'HudSnapshot',
    'PerfMetricsSnapshot',
    'HeroSim',
    'EnemySim',
    'DungeonFloor',
    'DungeonSimulation',
    'DungeonGenerator',
    'GroupSpawn',
    'GroupMemberSpawn',
    'EnemySpatialGrid',
    'PackBrain',
    'InputState',
    'ArmSolveResult',
    'ArmCollisionInput',
    'PlatformSurface',
    'StairSurface',
    'RampSurface',
    'PolygonHeightField',
    'HoundTrailRenderer',
    'LocationLoadStateMachine',
  ]);

  // Auto-enroll uniquely declared non-inherited project classes/objects with non-empty members
  for (const [cName, info] of classTable.entries()) {
    if (
      info.fileCount === 1 &&
      !info.hasSupertype &&
      !info.isInterface &&
      !info.isEnum &&
      !info.isOpenOrSealed &&
      info.members.size > 0 &&
      !/^(Color|Log|Matrix|Result|Buffer|State|Node|Entry|Item|Edge|Cell|Rect|Point)$/.test(cName)
    ) {
      CHECKED_MEMBER_TYPES.add(cName);
    }
  }

  const ARG_TYPE_GUARDS = new Set([
    'CatacombData', 'DungeonFloor', 'EnemyKind', 'Biome', 'LootKind',
    'EnemySim', 'HeroSim', 'CatacombDebugConfig', 'Level1Config',
  ]);

  for (const { rel, raw, stripped } of parsedFiles) {
    const body = stripped.replace(/^\s*(?:package|import)\s+.*$/gm, (line) => ' '.repeat(line.length));

    // 7a. Pure/GL boundary check
    if (rel.startsWith('app/src/main/java/com/example/game/')) {
      for (const m of raw.matchAll(/^\s*import\s+(com\.example\.gl(?:\.[^\s]+)?|android\.opengl(?:\.[^\s]+)?)/gm)) {
        errors.push(`${rel}:${lineNumberAt(raw, m.index)}: pure/GL boundary violation — '${m[1]}' must not be imported in com.example.game`);
      }
    }

    // 7b. Duplicate imports
    const seenImports = new Set();
    for (const m of raw.matchAll(/^\s*import\s+([A-Za-z0-9_.*]+(?:\s+as\s+[A-Za-z_]\w*)?)\s*$/gm)) {
      const norm = m[1].replace(/\s+/g, ' ');
      if (seenImports.has(norm)) {
        errors.push(`${rel}:${lineNumberAt(raw, m.index)}: duplicate import '${norm}'`);
      } else {
        seenImports.add(norm);
      }
    }

    // 7c. R.string.* verification
    if (resStrings.size > 0) {
      for (const m of body.matchAll(/\bR\.string\.([A-Za-z_]\w*)\b/g)) {
        if (!resStrings.has(m[1])) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: missing string resource 'R.string.${m[1]}' in res/values/strings.xml`);
        }
      }
    }

    // 7d. Float property default using Double literal (e.g. 'val x: Float = 0.5')
    for (const m of body.matchAll(/\b(?:val|var)\s+([A-Za-z_]\w*)\s*:\s*Float\s*=\s*(-?\d+\.\d+)(?![fFdDeE\d_])/g)) {
      errors.push(`${rel}:${lineNumberAt(body, m.index)}: Float property '${m[1]}' initialized with Double literal '${m[2]}' (missing 'f')`);
    }

    // 7e. Top-level singleton & object member access (e.g. LEVEL1_CONFIG.jumpEnabled, DungeonGenerator.spawnEnemy)
    for (const [varName, typeName] of topLevelSingletons.entries()) {
      const info = classTable.get(typeName);
      if (!info || info.hasSupertype) continue;
      const re = new RegExp(`(?<![.:\\w])${varName}\\??\\.([A-Za-z_]\\w*)\\b`, 'g');
      for (const m of body.matchAll(re)) {
        const member = m[1];
        if (!info.members.has(member) && !KOTLIN_STD_MEMBERS.has(member)) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: unresolved member '${varName}.${member}' (not declared on ${typeName})`);
        } else if (rel !== info.file && info.privateMembers.has(member)) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: INVISIBLE_REFERENCE — '${varName}.${member}' is private in ${typeName}`);
        }
      }
    }
    for (const [objName, info] of classTable.entries()) {
      if (!info.isObject || info.hasSupertype || info.fileCount > 1) continue;
      const re = new RegExp(`(?<![.\\w])${objName}\\.([A-Za-z_]\\w*)\\b`, 'g');
      for (const m of body.matchAll(re)) {
        const member = m[1];
        if (!info.members.has(member) && !KOTLIN_STD_MEMBERS.has(member)) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: unresolved object member '${objName}.${member}'`);
        } else if (rel !== info.file && info.privateMembers.has(member)) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: INVISIBLE_REFERENCE — '${objName}.${member}' is private in ${objName}`);
        }
      }
    }

    // 7f. Companion object & nested type access on checked config/model classes
    for (const typeName of CHECKED_MEMBER_TYPES) {
      const info = classTable.get(typeName);
      if (!info || info.companion.size === 0) continue;
      const re = new RegExp(`(?<![.\\w])${typeName}\\.([A-Za-z_]\\w*)\\b`, 'g');
      for (const m of body.matchAll(re)) {
        const member = m[1];
        if (!info.companion.has(member) && !info.members.has(member) && member !== 'Companion') {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: unresolved companion member '${typeName}.${member}'`);
        }
      }
    }

    // 7g. Explicitly typed (including nullable '?'), inferred, and aliased local/parameter/property receiver checks + visibility
    const typedVars = new Map();
    const recordTypedVar = (vName, tName) => {
      if (!tName) return;
      const prev = typedVars.get(vName);
      if (prev && prev !== tName) {
        typedVars.set(vName, '__AMBIGUOUS__');
      } else if (!prev) {
        typedVars.set(vName, tName);
      }
    };
    for (const m of body.matchAll(/(?:val|var|\(|,)\s*([a-z][A-Za-z0-9_]*)\s*:\s*([A-Z][A-Za-z0-9_]*)([?<.]?)/g)) {
      const suffix = m[3];
      recordTypedVar(m[1], suffix === '<' || suffix === '.' ? '__GENERIC__' : m[2]);
    }
    for (const m of body.matchAll(/\bfor\s*\(\s*(?:\([^)]+\)|([a-z][A-Za-z0-9_]*))\s+in\b/g)) {
      if (m[1]) recordTypedVar(m[1], '__FOR_VAR__');
    }
    for (const m of body.matchAll(/\{\s*([a-z][A-Za-z0-9_]*(?:\s*,\s*[a-z][A-Za-z0-9_]*)*)\s*->/g)) {
      for (const p of m[1].split(',')) {
        const pName = p.trim();
        if (pName) recordTypedVar(pName, '__LAMBDA_PARAM__');
      }
    }
    for (const m of body.matchAll(/\b(?:val|var)\s+([a-z][A-Za-z0-9_]*)\s*=/g)) {
      const rhsSlice = body.slice(m.index + m[0].length).split('\n')[0];
      const ctorM = rhsSlice.match(/^\s*(?:[A-Za-z_]\w*\.)*([A-Z][A-Z0-9_]{2,}|[A-Z][A-Za-z0-9_]*\s*\()/);
      if (ctorM) {
        const rhs = ctorM[1].replace(/\s*\($/, '');
        const tName = topLevelSingletons.get(rhs) || rhs;
        recordTypedVar(m[1], tName);
      }
    }
    // Propagate variable aliases & simple property chains (e.g. 'val pm = perfMetrics', 'val l1 = floor.level1')
    for (let pass = 0; pass < 3; pass++) {
      for (const m of body.matchAll(/\b(?:val|var)\s+([a-z][A-Za-z0-9_]*)\s*=\s*([a-z][A-Za-z0-9_]*)(?:\s*!!\s*)?(?:\s*(?:\/\/.*)?$|\n)/gm)) {
        const rhsType = typedVars.get(m[2]);
        if (rhsType && rhsType !== '__AMBIGUOUS__') {
          recordTypedVar(m[1], rhsType);
        }
      }
      for (const m of body.matchAll(/\b(?:val|var)\s+([a-z][A-Za-z0-9_]*)\s*=\s*([a-z][A-Za-z0-9_]*)\??\.([A-Za-z_]\w*)(?:\s*!!\s*)?(?:\s*(?:\/\/.*)?$|\n)/gm)) {
        const baseType = typedVars.get(m[2]);
        const baseInfo = baseType && baseType !== '__AMBIGUOUS__' ? classTable.get(baseType) : null;
        const propType = baseInfo?.propTypes?.get(m[3]);
        if (propType) recordTypedVar(m[1], propType);
      }
    }
    // Mark any variable reassigned/re-declared with an unresolved RHS as ambiguous to avoid cross-function collisions
    for (const m of body.matchAll(/\b(?:val|var)\s+([a-z][A-Za-z0-9_]*)\s*=/g)) {
      const rhsSlice = body.slice(m.index + m[0].length).split('\n')[0].trim();
      const matchedCtor = /^(?:[A-Za-z_]\w*\.)*(?:[A-Z][A-Z0-9_]{2,}|[A-Z][A-Za-z0-9_]*\s*\()/.test(rhsSlice);
      const matchedAlias = /^[a-z][A-Za-z0-9_]*(?:\??\.[A-Za-z_]\w*)?(?:\s*!!\s*)?$/.test(rhsSlice);
      if (!matchedCtor && !matchedAlias && typedVars.has(m[1])) {
        typedVars.set(m[1], '__AMBIGUOUS__');
      }
    }

    for (const [vName, tName] of typedVars.entries()) {
      if (tName === '__AMBIGUOUS__' || !CHECKED_MEMBER_TYPES.has(tName)) continue;
      const info = classTable.get(tName);
      if (!info || info.hasSupertype) continue;
      const re = new RegExp(`(?<![.:\\w])${vName}\\??\\.([A-Za-z_]\\w*)\\b`, 'g');
      for (const m of body.matchAll(re)) {
        const member = m[1];
        if (!info.members.has(member) && !KOTLIN_STD_MEMBERS.has(member)) {
          errors.push(`${rel}:${lineNumberAt(body, m.index)}: unresolved member '${vName}.${member}' (type ${tName})`);
          continue;
        }
        if (rel !== info.file) {
          if (info.privateMembers.has(member)) {
            errors.push(`${rel}:${lineNumberAt(body, m.index)}: INVISIBLE_REFERENCE — '${vName}.${member}' is private in ${tName}`);
          } else if (info.privateSetProps.has(member)) {
            const after = body.slice(m.index + m[0].length);
            if (/^\s*(?:=(?!=)|[+\-*/%]=|\+\+|--)/.test(after)) {
              errors.push(`${rel}:${lineNumberAt(body, m.index)}: INVISIBLE_REFERENCE — setter of '${tName}.${member}' is private`);
            }
          }
        }
      }
    }

    // 7h. Non-exhaustive `when` over project enums and sealed interfaces
    for (const m of body.matchAll(/\bwhen\s*\(/g)) {
      const pOpen = m.index + m[0].length - 1;
      const pClose = findMatchingParen(body, pOpen);
      if (pClose < 0) continue;
      let bIdx = pClose + 1;
      while (bIdx < body.length && /\s/.test(body[bIdx])) bIdx += 1;
      if (body[bIdx] !== '{') continue;
      const bClose = findMatchingBrace(body, bIdx);
      if (bClose < 0) continue;
      const wBody = body.slice(bIdx + 1, bClose);

      // Determine whether `when` is used in an expression position (requiring exhaustiveness in Kotlin)
      const beforeWhen = body.slice(Math.max(0, m.index - 40), m.index).replace(/\s+$/, '');
      const isExprWhen = /(?:=|return|->|\(|,|\?:|:)$/.test(beforeWhen);

      // Scan top-level branch conditions (before '->') inside this `when` for `else ->`, `Enum.ENTRY`, or `is Sealed.Sub`
      let depth = 0;
      let hasTopElse = false;
      let inBranchRhs = false;
      const coveredEnums = new Map(); // EnumName -> Set<ENTRY>
      const coveredSealed = new Map(); // SealedName -> Set<Sub>
      let idx = 0;
      while (idx < wBody.length) {
        const ch = wBody[idx];
        if (ch === '{' || ch === '(') {
          depth += 1;
          idx += 1;
          continue;
        }
        if (ch === '}' || ch === ')') {
          depth = Math.max(0, depth - 1);
          if (depth === 0) inBranchRhs = false;
          idx += 1;
          continue;
        }
        if (depth === 0) {
          if (ch === '\n' || ch === ';') {
            inBranchRhs = false;
            idx += 1;
            continue;
          }
          const rest = wBody.slice(idx);
          if (rest.startsWith('->')) {
            inBranchRhs = true;
            idx += 2;
            continue;
          }
          if (!inBranchRhs) {
            const elseM = rest.match(/^else\s*->/);
            if (elseM && (idx === 0 || !/\w/.test(wBody[idx - 1]))) {
              hasTopElse = true;
              inBranchRhs = true;
              idx += elseM[0].length;
              continue;
            }
            const enumM = rest.match(/^([A-Z][A-Za-z0-9_]*)\.([A-Z][A-Z0-9_]*)\b/);
            if (enumM && enumEntriesMap.has(enumM[1]) && (idx === 0 || !/\w/.test(wBody[idx - 1]))) {
              if (!coveredEnums.has(enumM[1])) coveredEnums.set(enumM[1], new Set());
              coveredEnums.get(enumM[1]).add(enumM[2]);
              idx += enumM[0].length;
              continue;
            }
            const sealedM = rest.match(/^is\s+([A-Z][A-Za-z0-9_]*)\.([A-Z][A-Za-z0-9_]*)\b/);
            if (sealedM && sealedSubclassesMap.has(sealedM[1]) && (idx === 0 || !/\w/.test(wBody[idx - 1]))) {
              if (!coveredSealed.has(sealedM[1])) coveredSealed.set(sealedM[1], new Set());
              coveredSealed.get(sealedM[1]).add(sealedM[2]);
              idx += sealedM[0].length;
              continue;
            }
          }
        }
        idx += 1;
      }

      if (!hasTopElse && isExprWhen) {
        for (const [eName, cov] of coveredEnums.entries()) {
          const allEntries = enumEntriesMap.get(eName);
          const missing = [...allEntries].filter((e) => !cov.has(e));
          if (missing.length > 0) {
            errors.push(`${rel}:${lineNumberAt(body, m.index)}: non-exhaustive 'when' over ${eName} (missing: ${missing.slice(0, 5).join(', ')}${missing.length > 5 ? ', ...' : ''})`);
          }
        }
        for (const [sName, cov] of coveredSealed.entries()) {
          const allSubs = sealedSubclassesMap.get(sName);
          const missing = [...allSubs].filter((s) => !cov.has(s));
          if (missing.length > 0) {
            errors.push(`${rel}:${lineNumberAt(body, m.index)}: non-exhaustive 'when' over ${sName} (missing: ${missing.slice(0, 5).join(', ')}${missing.length > 5 ? ', ...' : ''})`);
          }
        }
      }
    }

    // 7i. Increment/decrement (`++`/`--`) on function-typed val parameters
    for (const m of body.matchAll(/\bfun\s+(?:<[^>]+>\s*)?[A-Za-z_]\w*\s*\(/g)) {
      const pOpen = m.index + m[0].length - 1;
      const pClose = findMatchingParen(body, pOpen);
      if (pClose < 0) continue;
      const paramsStr = body.slice(pOpen + 1, pClose);
      const fnParams = [];
      for (const part of splitTopLevelCommas(paramsStr)) {
        const pm = part.match(/^\s*([a-z][A-Za-z0-9_]*)\s*:\s*\([^)]*\)\s*->/);
        if (pm) fnParams.push(pm[1]);
      }
      if (fnParams.length === 0) continue;
      let bIdx = pClose + 1;
      while (bIdx < body.length && body[bIdx] !== '{' && body[bIdx] !== '\n') bIdx += 1;
      if (body[bIdx] !== '{') {
        const eqOrBrace = body.slice(pClose + 1).search(/[{=]/);
        if (eqOrBrace < 0) continue;
        if (body[pClose + 1 + eqOrBrace] !== '{') continue;
        bIdx = pClose + 1 + eqOrBrace;
      }
      const bClose = findMatchingBrace(body, bIdx);
      if (bClose < 0) continue;
      const fnBody = body.slice(bIdx + 1, bClose);
      for (const fp of fnParams) {
        const incRe = new RegExp(`(?<![.\\w])${fp}\\s*(?:\\+\\+|--)`, 'g');
        for (const im of fnBody.matchAll(incRe)) {
          errors.push(`${rel}:${lineNumberAt(body, bIdx + 1 + im.index)}: invalid '++'/'--' on function-typed parameter '${fp}' (missing '()')`);
        }
      }
    }

    // 7j. Labeled returns targeting inline Compose runtime/layout lambdas (can trigger D8 $$$NON_LOCAL_RETURN$$$ errors)
    for (const m of body.matchAll(/\breturn@(key|remember|LaunchedEffect|DisposableEffect|SideEffect|CompositionLocalProvider|Crossfade|AnimatedVisibility|AnimatedContent|AndroidView|Box|BoxWithConstraints|Column|Row|Surface|Card|Dialog|ModalBottomSheet|LazyColumn|LazyRow)\b/g)) {
      errors.push(`${rel}:${lineNumberAt(body, m.index)}: avoid labeled 'return@${m[1]}' inside Compose lambda (use explicit if/else or extract a @Composable helper)`);
    }

    // 7k. Unique project function arity & obvious positional domain-type mismatch checks
    for (const m of body.matchAll(/(?<![A-Za-z0-9_])([a-z][A-Za-z0-9_]*)\s*\(/g)) {
      const fnName = m[1];
      const sig = uniqueFunSigs.get(fnName);
      if (!sig || sig.ambiguous) continue;
      const before = body.slice(Math.max(0, m.index - 24), m.index);
      if (/\bfun\s+$/.test(before) || /\bfun\s+<[^>]+>\s*$/.test(before)) continue;
      const dotCheck = before.match(/([A-Za-z_]\w*)\s*\??\.\s*$/);
      if (dotCheck) {
        const recv = dotCheck[1];
        let recvType = null;
        if (topLevelSingletons.has(recv)) recvType = topLevelSingletons.get(recv);
        else if (classTable.get(recv)?.isObject) recvType = recv;
        else if (typedVars.has(recv)) recvType = typedVars.get(recv);

        if (recv === 'this') {
          if (sig.file !== rel || sig.isTopLevel) continue;
        } else {
          const recvInfo = recvType && recvType !== '__AMBIGUOUS__' ? classTable.get(recvType) : null;
          if (!recvInfo || sig.isTopLevel || !recvInfo.members.has(fnName)) continue;
        }
      } else if (!sig.isTopLevel && sig.file !== rel) {
        // Member method declared in another file cannot be invoked bare here
        continue;
      }
      const pOpen = m.index + m[0].length - 1;
      const pClose = findMatchingParen(body, pOpen);
      if (pClose < 0) continue;
      const argsStr = body.slice(pOpen + 1, pClose);
      const rawArgsStr = raw.slice(pOpen + 1, pClose);
      const args = rawArgsStr.trim().length === 0 ? [] : splitTopLevelCommas(argsStr);
      const afterClose = body.slice(pClose + 1);
      const hasTrailingLambda = /^\s*\{/.test(afterClose);
      const argCount = args.length + (hasTrailingLambda ? 1 : 0);
      if (argCount < sig.minArgs || argCount > sig.maxArgs) {
        errors.push(`${rel}:${lineNumberAt(body, m.index)}: wrong argument count in call to '${fnName}': got ${argCount}, expected ${sig.minArgs}..${sig.maxArgs}`);
      } else {
        for (let ai = 0; ai < args.length && ai < sig.paramTypes.length; ai++) {
          const argTrim = args[ai].trim();
          if (/^[A-Za-z_]\w*\s*=(?!=)/.test(argTrim)) continue; // named arg handled by check #4
          const expected = sig.paramTypes[ai];
          if (ARG_TYPE_GUARDS.has(expected) && (/^-?\d+(?:\.\d+)?[fFL]?$/.test(argTrim) || /^[a-z][A-Za-z0-9_]*\.[xyz]\b/.test(argTrim))) {
            errors.push(`${rel}:${lineNumberAt(body, m.index)}: likely argument-order/type mismatch for param #${ai + 1} (${expected}) in call to '${fnName}': got '${argTrim}'`);
          }
        }
      }
    }
  }

  // 8. Basic XML tag balance check for AndroidManifest.xml and res/**/*.xml
  const xmlFiles = walkFiles(path.join(APP_SRC_DIR, 'main'), (f) => f.endsWith('.xml')).sort();
  for (const xf of xmlFiles) {
    const rel = path.relative(ROOT, xf);
    const xml = fs.readFileSync(xf, 'utf8')
      .replace(/<!--[\s\S]*?-->/g, '')
      .replace(/<\?[\s\S]*?\?>/g, '');
    const stack = [];
    for (const m of xml.matchAll(/<\/?([A-Za-z_][\w:.-]*)(?:\s[^<>]*?)?(\/?)>/g)) {
      const full = m[0];
      const tag = m[1];
      const selfClose = m[2] === '/';
      if (full.startsWith('</')) {
        if (stack.length === 0 || stack[stack.length - 1] !== tag) {
          errors.push(`${rel}: mismatched XML closing tag </${tag}>`);
          break;
        }
        stack.pop();
      } else if (!selfClose) {
        stack.push(tag);
      }
    }
    if (stack.length > 0) {
      errors.push(`${rel}: unclosed XML tag <${stack[stack.length - 1]}>`);
    }
  }

  return {
    errors,
    stats: {
      ktFiles: ktFiles.length,
      singletons: topLevelSingletons.size,
      classes: classTable.size,
      xmlFiles: xmlFiles.length,
    },
  };
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const { errors, stats } = runKotlinChecks(process.cwd());
  if (errors.length > 0) {
    console.error(`\n[check-kotlin] Found ${errors.length} Android/Kotlin preflight error(s):`);
    for (const err of errors) {
      console.error(`  - ${err}`);
    }
    process.exit(1);
  }
  console.log(`[check-kotlin] Verified ${stats.ktFiles} Kotlin files, ${stats.singletons} singleton(s), ${stats.classes} class/object defs, and ${stats.xmlFiles} XML files: OK`);
}
