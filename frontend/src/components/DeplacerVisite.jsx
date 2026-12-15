import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { chargerCreneauxPourDeplacer, deplacer, formatHeure, formatJour } from '../services/rendezVous'
import { erreursApi } from './Formulaire'
import ChoixCreneau from './ChoixCreneau'

/** RA18 : le membre ou l'agent choisit un autre créneau libre ; l'ancien redevient libre dès la validation. */
export default function DeplacerVisite({ rdv, role, onDeplace, onFermer }) {
  const { t, i18n } = useTranslation()
  const langue = i18n.resolvedLanguage
  const queryClient = useQueryClient()
  const [creneau, setCreneau] = useState(null)

  const creneaux = useQuery({ queryKey: ['creneaux', 'deplacer', rdv.id], queryFn: () => chargerCreneauxPourDeplacer(rdv.id), gcTime: 0 })
  const deplacement = useMutation({
    mutationFn: () => deplacer(rdv.id, creneau.dateHeure),
    onSuccess: (visite) => onDeplace(visite),
    // Créneau pris entre-temps : la liste se recharge, le choix est à refaire
    onError: () => setCreneau(null),
    onSettled: () => {
      queryClient.invalidateQueries({ queryKey: ['rendez-vous'] })
      queryClient.invalidateQueries({ queryKey: ['creneaux'] })
    },
  })
  const erreur = deplacement.error ?? creneaux.error
  const { message, champs } = erreur ? erreursApi(erreur, t) : {}

  return (
    <section aria-label={t('rdv.deplacement.titre')} className="mt-4 space-y-4 border-t border-gray-200 pt-4">
      <div>
        <h3 className="font-titre font-bold text-nuit">{t('rdv.deplacement.titre')}</h3>
        <p className="text-sm text-gray-600">{t(role === 'agent' ? 'rdv.deplacement.explicationAgent' : 'rdv.deplacement.explicationMembre')}</p>
      </div>
      {erreur && <p role="alert" className="rounded-lg bg-erreur/10 px-4 py-3 text-erreur">{Object.values(champs ?? {})[0] ?? message}</p>}
      {creneaux.isPending && <p className="text-gray-500">{t('commun.chargement')}</p>}
      {creneaux.data?.length === 0 && <p className="text-gray-600">{t('rdv.deplacement.aucun')}</p>}
      {creneaux.data?.length > 0 && (
        <div className="max-h-80 space-y-4 overflow-y-auto pr-2">
          <ChoixCreneau creneaux={creneaux.data} choisi={creneau} onChoix={setCreneau} />
        </div>
      )}
      {creneau && (
        <p className="text-sm text-nuit">
          {t('rdv.deplacement.nouvelleDate')} : <strong>{formatJour(creneau.dateHeure, langue)} · {formatHeure(creneau.dateHeure, langue)}</strong>
        </p>
      )}
      <div className="flex flex-wrap gap-2">
        <button type="button" disabled={!creneau || deplacement.isPending} onClick={() => deplacement.mutate()}
          className="rounded-lg bg-turquoise px-4 py-2 font-titre font-semibold text-white hover:bg-turquoise/90 disabled:opacity-60">
          {t('rdv.deplacement.valider')}
        </button>
        <button type="button" onClick={onFermer} className="rounded-lg px-4 py-2 font-titre font-semibold text-nuit hover:bg-perle">
          {t('rdv.deplacement.fermer')}
        </button>
      </div>
    </section>
  )
}
