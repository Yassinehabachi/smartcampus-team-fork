import "@testing-library/jest-dom/vitest";

// jsdom n'implemente pas scrollIntoView.
if (!Element.prototype.scrollIntoView) {
  Element.prototype.scrollIntoView = () => {};
}
