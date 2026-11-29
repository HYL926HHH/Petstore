(function () {
    var INTERACTIVE = "button, a, label, summary, select, textarea, input, [role='button'], .photo-pick, tr[data-href]";
    var SHOW_MS = 260;
    var reduceMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    var pending = false;

    function ripple(target, x, y) {
        var overlay = document.createElement("div");
        overlay.className = "droplet-clip";
        var drop = document.createElement("span");
        drop.className = "droplet";
        var size;

        if (target) {
            var rect = target.getBoundingClientRect();
            overlay.style.left = rect.left + "px";
            overlay.style.top = rect.top + "px";
            overlay.style.width = rect.width + "px";
            overlay.style.height = rect.height + "px";
            overlay.style.borderRadius = getComputedStyle(target).borderRadius;
            drop.style.left = (x - rect.left) + "px";
            drop.style.top = (y - rect.top) + "px";
            size = Math.max(rect.width, rect.height) * 2.1;
        } else {
            overlay.className += " droplet-free";
            overlay.style.left = (x - 70) + "px";
            overlay.style.top = (y - 70) + "px";
            overlay.style.width = "140px";
            overlay.style.height = "140px";
            overlay.style.borderRadius = "50%";
            drop.style.left = "70px";
            drop.style.top = "70px";
            size = 140;
        }

        drop.style.width = size + "px";
        drop.style.height = size + "px";
        overlay.appendChild(drop);
        document.body.appendChild(overlay);
        window.setTimeout(function () { overlay.remove(); }, 1100);
    }

    function isPlainLeftClick(event) {
        return event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey;
    }

    document.addEventListener("click", function (event) {
        if (reduceMotion || !event.target.closest) { return; }
        if (pending) { event.preventDefault(); return; }

        var target = event.target.closest(INTERACTIVE);
        if (target && target.disabled) { return; }
        if (target && target.tagName === "LABEL" && target.control && target.control !== event.target) {
            // the label's own control will fire a click of its own
            return;
        }

        var x = event.clientX;
        var y = event.clientY;
        if (!x && !y && target) {
            var box = target.getBoundingClientRect();
            x = box.left + box.width / 2;
            y = box.top + box.height / 2;
        }
        ripple(target, x, y);

        if (event.defaultPrevented || !target || !isPlainLeftClick(event)) { return; }

        var link = target.tagName === "A" ? target : null;
        if (link && link.href && !link.target && !link.hasAttribute("download")
                && link.origin === window.location.origin
                && link.getAttribute("href").charAt(0) !== "#") {
            event.preventDefault();
            pending = true;
            window.setTimeout(function () { window.location.href = link.href; }, SHOW_MS);
            return;
        }

        var submit = (target.tagName === "BUTTON" && (target.type === "submit" || !target.hasAttribute("type")))
                || (target.tagName === "INPUT" && target.type === "submit");
        if (submit && target.form && target.form.checkValidity()) {
            var form = target.form;
            event.preventDefault();
            pending = true;
            window.setTimeout(function () {
                pending = false;
                if (typeof form.requestSubmit === "function") {
                    form.requestSubmit(target);
                } else {
                    form.submit();
                }
            }, SHOW_MS);
        }
    });

    window.addEventListener("pageshow", function () { pending = false; });
})();
