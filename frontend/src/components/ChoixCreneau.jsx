import { useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { formatHeure, formatJour, formatMontant, jourDe } from '../services/rendezVous'

/** Créneaux libres groupés par jour : sert à réserver une visite (M4) comme à la déplacer (RA18). */
export default function ChoixCreneau({ creneaux, choisi, onChoix }) {
  const { t, i18n } = useTranslation()
  const langue = i18n.resolvedLanguage
  const jours = useMemo(() => {
    const parJour = new Map()
    for (const c of creneaux) {
      if (!parJour.has(jourDe(c.dateHeure))) parJour.set(jourDe(c.dateHeure), [])
      parJour.get(jourDe(c.dateHeure)).push(c)
    }
    return [...parJour.values()]
  }, [creneaux])

  return jours.map((creneauxDuJour) => (
    <fieldset key={jourDe(creneauxDuJour[0].dateHeure)}>
      <legend className="font-titre font-bold text-nuit first-letter:uppercase">{formatJour(creneauxDuJour[0].dateHeure, langue)}</legend>
      <div className="mt-2 flex flex-wrap gap-2">
        {creneauxDuJour.map((c) => (
          <button key={c.dateHeure} type="button" onClick={() => onChoix(c)} aria-pressed={choisi?.dateHeure === c.dateHeure}
            className={`rounded-lg border-2 px-3 py-2 text-sm font-semibold ${
              choisi?.dateHeure === c.dateHeure ? 'border-corail bg-corail text-white'
                : c.type === 'premium' ? 'border-ambre text-nuit hover:bg-ambre/20' : 'border-gray-300 text-nuit hover:bg-perle'
            }`}>
            {formatHeure(c.dateHeure, langue)}
            {c.type === 'premium' && <span className="ml-2 text-xs font-normal">{t('rdv.premium')} · {formatMontant(c.prix, langue)}</span>}
          </button>
        ))}
      </div>
    </fieldset>
  ))
}
