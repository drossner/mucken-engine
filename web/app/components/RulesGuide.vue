<template>
  <component :is="embedded ? 'section' : 'details'" class="rules-guide" :class="{ panel: !embedded }">
    <summary v-if="!embedded">So geht Mucken · Regeln &amp; Trumpfreihenfolge</summary>
    <div class="rules-content">
      <p>Vier Plätze, zwei Teams: Platz 1 &amp; 3 gegen Platz 2 &amp; 4. Jeder erhält sechs Karten.
        Wer nicht mit Menschen besetzt ist, wird von der KI gespielt.</p>
      <h3>Ansagen</h3>
      <p>Vorhand (links vom Geber) beginnt, dann geht es im Uhrzeigersinn weiter; der Geber
        ist zuletzt dran. Nach jeder Runde rückt der Geber einen Platz weiter.</p>
      <p>„Weiter“ ist Passen, „Muck“ und „Wenz“ sind echte Ansagen. Wenn alle passen, wird
        Pflichtmuck um genau 1 Matchpunkt gespielt. Die Teams bleiben immer gleich.</p>
      <p>Die Rangfolge mit Grundwerten: Muck (2), Wenz (3), Schneider Muck (4),
        Schneider Wenz (5), Schwarz Muck (7), Schwarz Wenz (8).
        Nur eine höhere Ansage ist erlaubt. Nach einer Überbietung folgt eine weitere
        vollständige Ansagerunde, auch für Spieler, die zuvor gepasst haben.
        Ohne weitere Überbietung endet das Ansagen. Während des Kartenspiels wird die
        Trumpfregel nicht mehr geändert.</p>
      <h3>Kontra &amp; Re</h3>
      <p>Die Gegner eines angesagten Spiels dürfen Kontra geben (doppelter Wert), das
        ursprüngliche Ansagerteam kann mit Re antworten (vierfacher Wert). Das geht nur,
        bevor der jeweilige Spieler seine eigene erste Karte gespielt hat. Kontra
        beendet sofort alle weiteren Spielansagen. Beim Pflichtmuck gibt es kein Kontra.</p>
      <p>Bei normalen Spielen muss nach Kontra das Kontra-Team mindestens 61 Punkte
        erzielen, nach Re wieder das ursprüngliche Ansagerteam. Ein angesagtes
        Schneider-/Schwarz-Ziel bleibt dagegen immer beim ursprünglichen Ansagerteam.</p>
      <h3>Bedienen</h3>
      <p>Die erste Karte bestimmt, was bedient werden muss. Bei Trumpf musst du Trumpf spielen,
        sonst eine Nicht-Trumpfkarte derselben Farbe — sofern du eine hast. Nur wenn du nicht
        bedienen kannst, darfst du jede Karte spielen. Du musst nicht überstechen.</p>
      <h3>Trumpf · stärkste zuerst</h3>
      <p><strong>Muck:</strong> alle Ober, alle Unter, dann Herz Ass, Zehn, König, Neun.</p>
      <p><strong>Wenz:</strong> nur die vier Unter.</p>
      <p>Ober und Unter sind nach Farbe geordnet: Eichel &gt; Grün &gt; Herz &gt; Schellen.
        Bei Nicht-Trumpfkarten gilt: Ass &gt; Zehn &gt; König &gt; Ober &gt; Unter &gt; Neun
        (Karten, die Trumpf sind, werden ausgelassen).</p>
      <h3>Stiche &amp; Punkte</h3>
      <p>Der höchste Trumpf gewinnt. Ohne Trumpf gewinnt die höchste Karte der angespielten Farbe.
        Der Gewinner spielt den nächsten Stich aus.</p>
      <p>Augen: Ass 11 · Zehn 10 · König 4 · Ober 3 · Unter 2 · Neun 0.
        Insgesamt gibt es 120 Punkte. Bei normalen angesagten Spielen braucht das
        verpflichtete Team mehr als 60; bei 60:60 verliert es. Nur ein Pflichtmuck mit
        60:60 bleibt ohne Wertung.</p>
      <p>Schneider angesagt: Die Gegner dürfen höchstens 30 Punkte bekommen.
        Schwarz angesagt: Die Gegner dürfen keinen Stich machen — auch ein Stich
        aus vier Neunen zählt! Wird das Ziel verfehlt, gewinnt das andere Team,
        selbst wenn es weniger Kartenpunkte hat.</p>
      <p>Erreichter, nicht angesagter Schneider gibt +1, nicht angesagter Schwarz
        nochmals +1. Muck schwarz gewonnen zählt also 2 + 1 + 1 = 4;
        Schneider Muck schwarz gewonnen zählt 4 + 1 = 5. Kontra/Re verdoppeln erst
        danach den Gesamtwert. Pflichtmuck bleibt immer bei 1. Das erste Team mit
        mindestens 21 Matchpunkten gewinnt den Match.</p>
      <h3>Verbindung &amp; Bedienung</h3>
      <p>Du kannst die Seite neu laden und im selben Tab weiterspielen. Bei Verbindungsverlust
        bleibt dein Platz reserviert; nach zehn Sekunden übernimmt die KI vorübergehend.
        Mit „Raum verlassen“ gibst du den Platz auf. Karten und Plätze lassen sich mit Tab,
        Enter und Leertaste bedienen. Gold markiert erlaubte Karten.</p>
    </div>
  </component>
</template>

<script setup lang="ts">
defineProps<{ embedded?: boolean }>()
</script>
