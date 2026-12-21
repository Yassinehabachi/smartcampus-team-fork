import { Fragment, type ReactNode } from "react";

/** Rendu leger du texte de l'assistant : gras, code, listes et lignes de tableau. */
function inline(text: string, keyPrefix: string): ReactNode[] {
  const nodes: ReactNode[] = [];
  const pattern = /(\*\*[^*]+\*\*|`[^`]+`)/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  let index = 0;

  while ((match = pattern.exec(text)) !== null) {
    if (match.index > lastIndex) {
      nodes.push(text.slice(lastIndex, match.index));
    }
    const token = match[0];
    if (token.startsWith("**")) {
      nodes.push(<strong key={`${keyPrefix}-b-${index}`}>{token.slice(2, -2)}</strong>);
    } else {
      nodes.push(<code key={`${keyPrefix}-c-${index}`}>{token.slice(1, -1)}</code>);
    }
    lastIndex = match.index + token.length;
    index += 1;
  }
  if (lastIndex < text.length) {
    nodes.push(text.slice(lastIndex));
  }
  return nodes;
}

function tableRowToText(line: string): string {
  return line
    .split("|")
    .map((cell) => cell.trim())
    .filter((cell) => cell !== "" && !/^:?-{2,}:?$/.test(cell))
    .join(" · ");
}

export function MessageText({ content }: { content: string }) {
  const lines = content.split("\n");
  const blocks: ReactNode[] = [];
  let bullets: string[] = [];

  function flushBullets() {
    if (bullets.length === 0) return;
    const items = bullets;
    bullets = [];
    blocks.push(
      <ul key={`ul-${blocks.length}`}>
        {items.map((item, index) => (
          <li key={`li-${index}`}>{inline(item, `li-${blocks.length}-${index}`)}</li>
        ))}
      </ul>,
    );
  }

  lines.forEach((rawLine, lineIndex) => {
    const line = rawLine.trimEnd();
    if (line.trim() === "") {
      flushBullets();
      return;
    }
    if (/^\s*[-*•]\s+/.test(line)) {
      bullets.push(line.replace(/^\s*[-*•]\s+/, ""));
      return;
    }
    if (line.trim().startsWith("|")) {
      flushBullets();
      const text = tableRowToText(line);
      if (text !== "") {
        blocks.push(
          <p key={`tr-${lineIndex}`} className="msg-row">{inline(text, `tr-${lineIndex}`)}</p>,
        );
      }
      return;
    }
    flushBullets();
    blocks.push(
      <p key={`p-${lineIndex}`}>{inline(line, `p-${lineIndex}`)}</p>,
    );
  });
  flushBullets();

  return <div className="msg-text">{blocks.map((block, index) => (
    <Fragment key={index}>{block}</Fragment>
  ))}</div>;
}
