/// <reference path="../rules.d.ts" />

// Règles de l'ADR GEN-0095 (registre d'ADR au format Archgate, trois gabarits). Contrôles
// propres à Archgate : ni les contrats de .claude/scripts/contracts.sh ni les tests ne lisent l'en-tête, le nom
// ni les sections des ADR.
// - Décision § 2 : fichier {PRÉFIXE}-{NNNN}-{slug}.md, id {PRÉFIXE}-{NNNN}, préfixe du domaine, numéro unique
//   (registre et archive), titre # égal au title.
// - Décision § 3 : sections du plan commun, dans l'ordre, et statut en tête de Decision.
// - Décision § 1 : .archgate/adrs/ ne contient que .gitkeep.
// - Do : chaque ADR figure dans l'index README.md.
// - Compliance : les fonctions communes recopiées dans les règles (le scanner d'Archgate refuse tout import
//   local) sont identiques à leur version canonique, gabarit/fonctions-communes.ts.

const REGISTRY = "docs/architecture/adr";
const INDEX = `${REGISTRY}/README.md`;
const CONFIG = ".archgate/config.json";
const ADR_FILE = /^([A-Z]+)-(\d{4})-[^/]+\.md$/;
const BRIDGE_DIRECTORY = ".archgate/adrs";
const ARCHIVE = "docs/project/history/adr";
const REQUIRED_SECTIONS = [
  "Context",
  "Decision",
  "Do's and Don'ts",
  "Consequences",
  "Compliance and Enforcement",
  "References",
];
const STATUS_LINE = /^\*\*Statut : (?:proposée|acceptée) \(\d{4}-\d{2}-\d{2}\)\.\*\*/;
const COMMON_HELPERS = `${REGISTRY}/gabarit/fonctions-communes.ts`;
const HELPER_NAMES = ["Jeton", "finDeJeton", "masquerJava", "masquerCommentaires", "masquerXml", "ligne"];
// Préfixes des domaines intégrés à Archgate (reference/adr-schema) ; les domaines du projet sont lus dans CONFIG.
const BUILT_IN_PREFIXES: Record<string, string> = {
  architecture: "ARCH",
  backend: "BE",
  frontend: "FE",
  data: "DATA",
  general: "GEN",
};

async function registryAdrs(ctx: RuleContext): Promise<string[]> {
  // Le registre seul : sans gabarit/, qu'Archgate ne lit pas.
  return (await ctx.glob(`${REGISTRY}/*.md`))
    .filter((file) => ADR_FILE.test(file.split("/").pop() as string))
    .sort();
}

function frontmatter(text: string): Record<string, string> | null {
  const lines = text.split(/\r?\n/);
  if (lines[0] !== "---") return null;
  const end = lines.indexOf("---", 1);
  if (end < 0) return null;
  const fields: Record<string, string> = {};
  for (const line of lines.slice(1, end)) {
    const match = /^([a-zA-Z]+):\s*(.*?)\s*$/.exec(line);
    if (match) fields[match[1]] = match[2].replace(/^"(.*)"$/, "$1").replace(/\\"/g, '"');
  }
  return fields;
}

async function domainPrefixes(ctx: RuleContext): Promise<Record<string, string>> {
  const config = (await ctx.readJSON(CONFIG)) as { domains?: Record<string, string> };
  return { ...BUILT_IN_PREFIXES, ...(config.domains ?? {}) };
}

// Extrait de texte le bloc qui définit name (type ou fonction de premier niveau), fins de ligne normalisées.
function helperBlock(text: string, name: string): string | null {
  const source = text.replace(/\r\n/g, "\n");
  const start = new RegExp(`^(?:type ${name} =|function ${name}\\()`, "m").exec(source);
  if (start === null) return null;
  const terminator = name === "Jeton" ? ";\n" : "\n}\n";
  const end = source.indexOf(terminator, start.index);
  return end < 0 ? source.slice(start.index) : source.slice(start.index, end + terminator.length - 1);
}

export default {
  rules: {
    "adr-id-matches-file-name": {
      description:
        "Chaque ADR s'appelle {PRÉFIXE}-{NNNN}-{slug}.md, son id vaut {PRÉFIXE}-{NNNN} et le préfixe est celui de son domaine (décision § 2)",
      severity: "error",
      async check(ctx) {
        const adrs = await registryAdrs(ctx);
        if (adrs.length === 0) {
          ctx.report.violation({ message: `Aucun ADR {PRÉFIXE}-NNNN-*.md sous ${REGISTRY}/ : la règle ne peut rien vérifier.`, file: REGISTRY });
          return;
        }
        const prefixes = await domainPrefixes(ctx);
        for (const file of adrs) {
          const [, prefix, number] = ADR_FILE.exec(file.split("/").pop() as string) as RegExpExecArray;
          const fields = frontmatter(await ctx.readFile(file));
          if (fields === null) {
            ctx.report.violation({
              message: "L'ADR n'ouvre pas d'en-tête YAML en ligne 1 : Archgate ne le lit pas.",
              file,
              line: 1,
              fix: `Commencer le fichier par ---, id: ${prefix}-${number}, title, domain, rules, --- (gabarit ${REGISTRY}/gabarit/template.md).`,
            });
            continue;
          }
          if (fields.id !== `${prefix}-${number}`) {
            ctx.report.violation({
              message: `id ${fields.id ?? "(absent)"} : l'id d'un ADR reprend le début de son nom de fichier, ${prefix}-${number}.`,
              file,
              fix: `Écrire id: ${prefix}-${number} ; ne jamais renuméroter un ADR.`,
            });
          }
          const expected = prefixes[fields.domain ?? ""];
          if (expected !== prefix) {
            ctx.report.violation({
              message: `Le préfixe ${prefix} ne correspond pas au domaine ${fields.domain ?? "(absent)"} (préfixe attendu : ${expected ?? "domaine inconnu"}).`,
              file,
              fix: `Renommer le fichier et l'id avec le préfixe du domaine, ou corriger le domaine (${CONFIG} pour un domaine du projet).`,
            });
          }
        }
      },
    },

    "adr-number-is-unique": {
      description: "Un numéro à quatre chiffres ne désigne qu'un ADR, registre et archive compris (décision § 2)",
      severity: "error",
      async check(ctx) {
        const owners = new Map<string, string[]>();
        const files = [...(await ctx.glob(`${REGISTRY}/*.md`)), ...(await ctx.glob(`${ARCHIVE}/*.md`))];
        for (const file of files) {
          const number = /^(?:[A-Z]+-)?(\d{4})-/.exec(file.split("/").pop() as string)?.[1];
          if (number) owners.set(number, [...(owners.get(number) ?? []), file]);
        }
        for (const [number, paths] of [...owners].sort()) {
          if (paths.length > 1) {
            ctx.report.violation({
              message: `Le numéro ${number} est porté par plusieurs ADR : ${paths.sort().join(", ")}.`,
              file: paths[0],
              fix: "Donner au nouvel ADR le numéro suivant de l'index ; un numéro n'est jamais réutilisé.",
            });
          }
        }
      },
    },

    "adr-listed-in-index": {
      description: "Chaque ADR du registre a un lien dans l'index docs/architecture/adr/README.md",
      severity: "error",
      async check(ctx) {
        const index = await ctx.readFile(INDEX);
        for (const file of await registryAdrs(ctx)) {
          const name = file.split("/").pop() as string;
          if (!index.includes(`](${name})`)) {
            ctx.report.violation({
              message: `L'ADR ${name} n'a pas de lien dans l'index ${INDEX}.`,
              file,
              fix: `Ajouter une ligne | [${name.split("-").slice(0, 2).join("-")}](${name}) | … | à la table « Index » de ${INDEX}.`,
            });
          }
        }
      },
    },

    "adr-heading-matches-title": {
      description: "Le titre # de chaque ADR reprend exactement son title (décision § 2)",
      severity: "error",
      async check(ctx) {
        for (const file of await registryAdrs(ctx)) {
          const text = await ctx.readFile(file);
          const fields = frontmatter(text);
          if (fields === null || fields.title === undefined) continue;
          const heading = text.split(/\r?\n/).find((line) => line.startsWith("# "));
          if (heading !== `# ${fields.title}`) {
            ctx.report.violation({
              message: `Titre « ${heading ?? "(absent)"} » différent du title « ${fields.title} ».`,
              file,
              fix: `Écrire le titre # ${fields.title}.`,
            });
          }
        }
      },
    },

    "adr-has-template-sections": {
      description: "Chaque ADR du registre a exactement les sections du plan commun, dans l'ordre (décision § 3)",
      severity: "error",
      async check(ctx) {
        for (const file of await registryAdrs(ctx)) {
          const headings = (await ctx.readFile(file))
            .split(/\r?\n/)
            .map((line) => /^##\s+(.+?)\s*$/.exec(line)?.[1])
            .filter((heading): heading is string => heading !== undefined);
          if (headings.join("|") !== REQUIRED_SECTIONS.join("|")) {
            ctx.report.violation({
              message: `Sections « ${headings.join(" », « ")} » : le plan commun attend « ${REQUIRED_SECTIONS.join(" », « ")} ».`,
              file,
              fix: `Reprendre le plan des gabarits de ${REGISTRY}/gabarit/ ; un contenu propre à l'ADR va dans une sous-section ###.`,
            });
          }
        }
      },
    },

    "adr-status-opens-decision": {
      description: "La section Decision s'ouvre par **Statut : proposée | acceptée (AAAA-MM-JJ).** (décision § 3)",
      severity: "error",
      async check(ctx) {
        for (const file of await registryAdrs(ctx)) {
          const lines = (await ctx.readFile(file)).split(/\r?\n/);
          const decision = lines.indexOf("## Decision");
          if (decision < 0) continue;
          const first = lines.findIndex((line, index) => index > decision && line.trim() !== "");
          if (first < 0 || !STATUS_LINE.test(lines[first])) {
            ctx.report.violation({
              message: "La section Decision ne s'ouvre pas par le statut et la date de l'ADR.",
              file,
              line: decision + 1,
              fix: "Écrire **Statut : proposée (AAAA-MM-JJ).** ou **Statut : acceptée (AAAA-MM-JJ).** ; un ADR remplacé ou rejeté part dans l'archive.",
            });
          }
        }
      },
    },

    "archgate-adrs-holds-only-gitkeep": {
      description: ".archgate/adrs/ ne contient que .gitkeep : aucun pont ni second registre (décision § 1)",
      severity: "error",
      async check(ctx) {
        const files = await ctx.glob(`${BRIDGE_DIRECTORY}/**/*`);
        for (const file of files.sort()) {
          if (file === `${BRIDGE_DIRECTORY}/.gitkeep`) continue;
          ctx.report.violation({
            message: `${file} : ${BRIDGE_DIRECTORY}/ ne contient que .gitkeep ; le registre unique est ${REGISTRY}/.`,
            file,
            fix: `Supprimer ce fichier ; écrire ou modifier l'ADR dans ${REGISTRY}/.`,
          });
        }
      },
    },

    "rule-helpers-match-template": {
      description:
        "Les fonctions communes recopiées dans les règles sont identiques à gabarit/fonctions-communes.ts (Compliance)",
      severity: "error",
      async check(ctx) {
        const template = await ctx.readFile(COMMON_HELPERS);
        const canonical = new Map<string, string>();
        for (const name of HELPER_NAMES) {
          const block = helperBlock(template, name);
          if (block === null) {
            ctx.report.violation({ message: `${name} absent de ${COMMON_HELPERS}.`, file: COMMON_HELPERS });
            return;
          }
          canonical.set(name, block);
        }
        for (const file of (await ctx.glob(`${REGISTRY}/*.rules.ts`)).sort()) {
          const text = await ctx.readFile(file);
          for (const name of HELPER_NAMES) {
            const block = helperBlock(text, name);
            if (block === null || block === canonical.get(name)) continue;
            const normalized = text.replace(/\r\n/g, "\n");
            const line = normalized.slice(0, normalized.indexOf(block)).split("\n").length;
            ctx.report.violation({
              message: `${name} diffère de sa version canonique : les copies des fonctions communes restent identiques à ${COMMON_HELPERS}.`,
              file,
              line,
              fix: `Recopier ${name} depuis ${COMMON_HELPERS} ; une correction se fait dans le gabarit puis dans toutes les copies.`,
            });
          }
        }
      },
    },
  },
} satisfies RuleSet;
