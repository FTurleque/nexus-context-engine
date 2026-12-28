/// <reference path="../rules.d.ts" />

// Règle de l'ADR BE-0096 (tout fichier texte est indexé, reconnu par son contenu).
// - Décision : ProjectTextDecoder décide seul « texte ou binaire » ; aucun fichier texte n'est écarté
//   faute de langage ; SourceLanguage rend « text » par défaut.
// - Contrôle : ProjectScanner appelle ProjectTextDecoder ; ni lui ni ProjectScanVisitor ne testent la présence d'un langage ;
//   SourceLanguage déclare une constante d'identifiant "text". Seuls les commentaires sont effacés.

const SOURCE_LANGUAGE = "core/src/main/java/com/nexus/index/SourceLanguage.java";
const PROJECT_SCANNER = "core/src/main/java/com/nexus/index/scan/ProjectScanner.java";
const PROJECT_SCAN_VISITOR = "core/src/main/java/com/nexus/index/scan/ProjectScanVisitor.java";
const LANGUAGE_FILTER = /SourceLanguage\s*\.\s*detect\s*\([^;]*?\)\s*\.\s*(?:isPresent|isEmpty|orElseThrow)\b|\bOptional\s*<\s*SourceLanguage\s*>/;

/** Efface les commentaires et, sauf si garderLitteraux, les littéraux (longueur et sauts de ligne conservés). */
// Fonctions communes : copie conforme de gabarit/fonctions-communes.ts (contrôlée par GEN-0095).

type Jeton =
  | { type: "commentaire"; fin: number }
  | { type: "litteral"; fin: number; delimiteur: number }
  | { type: "code"; fin: number };

function finDeJeton(source: string, i: number): Jeton {
  const n = source.length;
  const c = source[i];
  if (c === "/" && source[i + 1] === "/") {
    const fin = source.indexOf("\n", i);
    return { type: "commentaire", fin: fin < 0 ? n : fin };
  }
  if (c === "/" && source[i + 1] === "*") {
    const fin = source.indexOf("*/", i + 2);
    return { type: "commentaire", fin: fin < 0 ? n : fin + 2 };
  }
  if (source.startsWith('"""', i)) {
    let j = i + 3;
    while (j < n && !source.startsWith('"""', j)) j += source[j] === "\\" ? 2 : 1;
    return { type: "litteral", fin: Math.min(n, j + 3), delimiteur: 3 };
  }
  if (c === '"' || c === "'") {
    let j = i + 1;
    while (j < n && source[j] !== c && source[j] !== "\n") j += source[j] === "\\" ? 2 : 1;
    return { type: "litteral", fin: Math.min(n, j + 1), delimiteur: 1 };
  }
  return { type: "code", fin: i + 1 };
}

function masquerJava(source: string, garderLitteraux = false): string {
  const out = source.split("");
  const effacer = (debut: number, fin: number) => {
    for (let k = debut; k < fin; k++) if (out[k] !== "\n" && out[k] !== "\r") out[k] = " ";
  };
  let i = 0;
  while (i < source.length) {
    const jeton = finDeJeton(source, i);
    if (jeton.type === "commentaire") effacer(i, jeton.fin);
    else if (jeton.type === "litteral" && !garderLitteraux) effacer(i + jeton.delimiteur, jeton.fin - jeton.delimiteur);
    i = jeton.fin;
  }
  return out.join("");
}

export default {
  rules: {
    "scanner-does-not-filter-by-extension": {
      description: "Le scan classe un fichier par son contenu et SourceLanguage déclare le langage text (BE-0096)",
      severity: "error",
      async check(ctx) {
        const scanner = masquerJava(await ctx.readFile(PROJECT_SCANNER), true);
        if (!/\bProjectTextDecoder\b/.test(scanner)) {
          ctx.report.violation({
            message: "ProjectScanner n'utilise pas ProjectTextDecoder : BE-0096 fait décider « texte ou binaire » par le contenu.",
            file: PROJECT_SCANNER,
            fix: "Classer le contenu lu par ProjectTextDecoder.",
          });
        }
        const visitor = masquerJava(await ctx.readFile(PROJECT_SCAN_VISITOR), true);
        for (const [file, source] of [[PROJECT_SCANNER, scanner], [PROJECT_SCAN_VISITOR, visitor]]) {
          if (LANGUAGE_FILTER.test(source)) {
            ctx.report.violation({
              message: "Le scan écarte un fichier sans langage reconnu : BE-0096 indexe tout fichier texte.",
              file,
              fix: "Utiliser le langage rendu par SourceLanguage, « text » par défaut, sans test de présence.",
            });
          }
        }
        const languages = masquerJava(await ctx.readFile(SOURCE_LANGUAGE), true);
        if (!/\b[A-Z_]+\s*\(\s*"text"/.test(languages)) {
          ctx.report.violation({
            message: "SourceLanguage ne déclare pas le langage par défaut « text » (BE-0096).",
            file: SOURCE_LANGUAGE,
            fix: 'Déclarer une constante d\'identifiant "text".',
          });
        }
      },
    },
  },
} satisfies RuleSet;
