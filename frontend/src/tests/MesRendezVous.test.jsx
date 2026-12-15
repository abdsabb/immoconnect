import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { rendre } from './rendu'
import MesRendezVous from '../pages/MesRendezVous'
import { api } from '../services/api'

const session = { utilisateur: { id: 1, role: 'membre' } }
vi.mock('../auth/AuthContext', () => ({ useAuth: () => session }))
vi.mock('../services/api', () => ({ api: { get: vi.fn(), patch: vi.fn() } }))

const dans = (heures) => new Date(Date.now() + heures * 3600_000).toISOString().slice(0, 19)
const VISITE = {
  id: 7, bienId: 3, bienTitre: 'Maison 4 chambres', agent: 'Aurore Fontaine', membre: 'Alice Benali',
  statut: 'confirme', type: 'standard', dateHeure: dans(72),
}
const PAYEE = { ...VISITE, type: 'premium', paiement: { montant: 15, statut: 'reussi' }, dateHeure: dans(10), remboursableJusquA: dans(-14) }
const LIBRE = { dateHeure: '2030-05-14T10:30:00', type: 'standard', prix: 0 }

const servir = (visite) => api.get.mockImplementation(async (url) => ({
  data: url === '/rendez-vous' ? [visite] : url === '/rendez-vous/7/creneaux' ? [LIBRE] : [],
}))

describe('Déplacer une visite (RA18)', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    session.utilisateur = { id: 1, role: 'membre' }
  })

  it.each(['membre', 'agent'])('propose les créneaux libres à un compte « %s » et envoie la nouvelle date', async (role) => {
    session.utilisateur = { id: 1, role }
    servir(VISITE)
    api.patch.mockResolvedValueOnce({ data: { ...VISITE, dateHeure: LIBRE.dateHeure } })
    const utilisateur = userEvent.setup()
    rendre(<MesRendezVous />)

    await utilisateur.click(await screen.findByRole('button', { name: 'Déplacer' }))
    const panneau = within(screen.getByRole('region', { name: 'Déplacer la visite' }))
    expect(panneau.getByRole('button', { name: 'Déplacer la visite ici' })).toBeDisabled()
    await utilisateur.click(await panneau.findByRole('button', { name: '10:30' }))
    await utilisateur.click(panneau.getByRole('button', { name: 'Déplacer la visite ici' }))

    expect(api.patch).toHaveBeenCalledWith('/rendez-vous/7/deplacer', { dateHeure: LIBRE.dateHeure })
    expect(await screen.findByRole('status')).toHaveTextContent(/visite déplacée au mardi 14 mai 10:30/i)
    expect(screen.queryByRole('region', { name: 'Déplacer la visite' })).not.toBeInTheDocument()
  })

  it('explique que le créneau vient d’être pris et fait choisir à nouveau', async () => {
    servir(VISITE)
    api.patch.mockRejectedValueOnce({ response: { status: 409, data: { type: 'https://www.immoconnect.be/erreurs/creneau-indisponible' } } })
    const utilisateur = userEvent.setup()
    rendre(<MesRendezVous />)

    await utilisateur.click(await screen.findByRole('button', { name: 'Déplacer' }))
    await utilisateur.click(await screen.findByRole('button', { name: '10:30' }))
    await utilisateur.click(screen.getByRole('button', { name: 'Déplacer la visite ici' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/vient d'être réservé/i)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Déplacer la visite ici' })).toBeDisabled())
  })

  it('moins de 24 h avant une visite payée, seul l’agent voit le bouton', async () => {
    servir(PAYEE)
    const { unmount } = rendre(<MesRendezVous />)
    expect(await screen.findByRole('button', { name: 'Annuler' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Déplacer' })).not.toBeInTheDocument()
    unmount()

    session.utilisateur = { id: 107, role: 'agent' }
    rendre(<MesRendezVous />)
    expect(await screen.findByRole('button', { name: 'Déplacer' })).toBeInTheDocument()
  })
})
