## ocr-resuls-in-ui

Displaying the OCR result in a tab. This is an example that you can tune.

1. Create the element
2. Add it to a tab, typically

### Create the `nuxeo-labs-ocr-results` Element

Add this element to your Studio Project in resources. For example, in a "elements" folder:

```html
<!--
`nuxeo-labs-ocr-results`
@group Nuxeo UI
@element nuxeo-labs-ocr-results

Displays the OCR results stored by the nuxeo-labs-ocr plugin (`ocr:results`), only when the document has the
`OCR` facet and at least one result.
    <nuxeo-labs-ocr-results document="[[document]]"></nuxeo-labs-ocr-results>

Ready to copy-paste and tune: labels are in English, change them in the template.
-->
<dom-module id="nuxeo-labs-ocr-results">
  <template>
    <style include="nuxeo-styles">
      .result {
        margin-bottom: 16px;
      }

      .title {
        display: flex;
        align-items: center;
        flex-wrap: wrap;
        gap: 8px;
        margin-bottom: 4px;
        font-family: monospace;
      }

      .badge {
        padding: 1px 8px;
        border-radius: 10px;
        font-family: var(--nuxeo-app-font, sans-serif);
        font-size: 0.8em;
        background-color: var(--nuxeo-warn-text, #e67e22);
        color: #fff;
      }

      .info {
        display: flex;
        flex-wrap: wrap;
        gap: 4px 24px;
        margin-bottom: 8px;
        font-size: 0.9em;
      }

      .info .label {
        margin-right: 4px;
        color: var(--secondary-text-color, #939caa);
      }

      .digest {
        word-break: break-all;
      }

      .text {
        max-height: 400px;
        overflow: auto;
        margin: 0;
        padding: 8px;
        border: 1px solid var(--nuxeo-border, #ddd);
        border-radius: 2px;
        background-color: var(--nuxeo-box, #fafafa);
        color: var(--nuxeo-text-default);
        font-family: monospace;
        font-size: 0.9em;
        white-space: pre-wrap;
        word-break: break-word;
      }

      .no-text {
        font-style: italic;
        color: var(--secondary-text-color, #939caa);
      }
    </style>

    <template is="dom-if" if="[[_hasResults(document)]]">
      <h5>OCR</h5>

      <template is="dom-repeat" items="[[document.properties.ocr:results]]" as="result">
        <div class="result">
          <div class="title">
            <span>[[result.xpath]]</span>
            <template is="dom-if" if="[[result.view]]">
              <span>(view [[result.view]])</span>
            </template>
            <template is="dom-if" if="[[result.truncated]]">
              <span class="badge"
                    title="Not the text of the whole file: page limit reached, or text cut to the maximum size">Truncated</span>
            </template>
          </div>

          <div class="info">
            <span><span class="label">Provider</span>[[result.provider]]</span>
            <span><span class="label">Languages</span>[[result.languages]]</span>
            <span><span class="label">Pages</span>[[result.pageCount]]</span>
            <span><span class="label">Duration</span>[[_formatDuration(result.durationMs)]]</span>
            <span><span class="label">Date</span>[[formatDateTime(result.date)]]</span>
            <span class="digest"><span class="label">Digest</span>[[result.digest]]</span>
          </div>

          <template is="dom-if" if="[[result.text]]">
            <pre class="text">[[result.text]]</pre>
          </template>
          <template is="dom-if" if="[[!result.text]]">
            <div class="no-text">No text found.</div>
          </template>
        </div>
      </template>
    </template>

  </template>

  <script>
  Polymer({
    is: 'nuxeo-labs-ocr-results',
    behaviors: [Nuxeo.LayoutBehavior],
    properties: {

      document: {
        type: Object
      }
    },

    // The OCR facet can be declared on the document type (Studio), then it stays when the last result is removed
    _hasResults: function (doc) {
      let hasResults = this.hasFacet(doc, 'OCR') && !!doc.properties && !!doc.properties['ocr:results']
        && doc.properties['ocr:results'].length > 0;
      return hasResults;
    },

    _formatDuration: function (ms) {
      if (ms === null || ms === undefined) {
        return '';
      }
      if (ms < 1000) {
        return ms + ' ms';
      }
      if (ms < 60000) {
        return (ms / 1000).toFixed(1) + ' s';
      }
      var seconds = Math.round(ms / 1000);
      return Math.floor(seconds / 60) + ' min ' + (seconds % 60) + ' s';
    }

  });
  </script>
</dom-module>
```
### Add to a Tabe

* Either create the Tab in Studio (do not forget to filter on the "OCR" facet)
* Or paste this in your `...-custom-bundle.html`

```html
<!-- Adapt the path, depending on the location where you stored the file -->
<link rel="import" href="nuxeo-labs-ocr-results.html">

<!-- Contribution of element 'nuxeo-page-item' for slot 'DOCUMENT_VIEWS_ITEMS' -->
<nuxeo-slot-content name="ocr-results" slot="DOCUMENT_VIEWS_ITEMS" order="30">
  <template>
    <nuxeo-filter document="[[document]]" facet="OCR">
      <template>
        <nuxeo-page-item name="ocr-results" label="OCR"></nuxeo-page-item>
      </template>
    </nuxeo-filter>
  </template>
</nuxeo-slot-content>
<!-- Contribution of element 'nuxeo-labs-ocr-results' for slot 'DOCUMENT_VIEWS_PAGES' -->
<nuxeo-slot-content name="ocr-results" slot="DOCUMENT_VIEWS_PAGES">
  <template>
    <nuxeo-labs-ocr-results document="[[document]]" name="ocr-results"></nuxeo-labs-ocr-results>
  </template>
</nuxeo-slot-content>
```