/** jsdom has no modal dialogs: the parts of the browser's behaviour that the component tests rely on. */
export function stubDialog(): void {
  HTMLDialogElement.prototype.showModal = function () {
    this.setAttribute('open', '');
  };
  HTMLDialogElement.prototype.close = function () {
    if (!this.hasAttribute('open')) return;
    this.removeAttribute('open');
    setTimeout(() => this.dispatchEvent(new Event('close'))); // later, as in a browser
  };
}
